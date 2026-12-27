package dev.jahir.blueprint.extensions

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import dev.jahir.blueprint.R
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

enum class OriginalIconSource {
    LOCAL,
    YINGYONGBAO,
    WANDOUJIA,
    FDROID,
}

data class ResolvedOriginalIcon(
    val drawable: Drawable,
    val source: OriginalIconSource,
    val packageName: String,
)

/**
 * China-friendly, Play-free original app icon fetcher with memory + disk caching.
 * Priority:
 *  1. Local installed package/component icon
 *  2. Tencent MyApp (sj.qq.com, strict pkg_name match to avoid recommended-app false hits)
 *  3. Wandoujia (wandoujia.com, package-verified)
 *  4. F-Droid (f-droid.org)
 */
object OnlineAppIconFetcher {
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    private const val CONNECT_TIMEOUT_MS = 4500
    private const val READ_TIMEOUT_MS = 5000
    private const val MAX_HTML_BYTES = 256 * 1024
    private const val MAX_IMAGE_BYTES = 2 * 1024 * 1024
    private const val MAX_DECODED_ICON_DIM = 512
    private const val NEGATIVE_CACHE_TTL_MS = 60_000L
    private const val MAX_DISK_CACHE_ENTRIES = 300

    private val diskLock = Any()

    private data class CachedEntry(
        val bitmap: Bitmap?,
        val source: OriginalIconSource?,
        val storedAtMs: Long = System.currentTimeMillis(),
    )

    private val memoryCache = object : LruCache<String, CachedEntry>(8 * 1024) {
        override fun sizeOf(key: String, value: CachedEntry): Int {
            val bmp = value.bitmap ?: return 1
            return maxOf(1, (bmp.byteCount / 1024))
        }
    }

    private val FDROID_ICON_REGEX =
        Regex("""https?://f-droid\.org/repo/[^"'\s\\<>]+icon[^"'\s\\<>]*\.(?:png|webp|jpe?g)""", RegexOption.IGNORE_CASE)

    fun resolveOriginalIcon(
        context: Context,
        resolution: IconPackageResolution,
    ): ResolvedOriginalIcon? {
        val installedPkg = resolution.installedPackage
        if (!installedPkg.isNullOrBlank()) {
            val local = runCatching {
                context.getOriginalAppIcon(installedPkg, resolution.installedComponent)
                    ?: context.tryLoadComponentIcon(installedPkg, resolution.installedComponent)
            }.getOrNull()
            if (local != null) {
                return ResolvedOriginalIcon(local, OriginalIconSource.LOCAL, installedPkg)
            }
        }

        val onlineEnabled = runCatching {
            context.resources.getBoolean(R.bool.fetch_online_original_icons)
        }.getOrDefault(true)
        if (!onlineEnabled) return null

        val candidates = buildList {
            resolution.primaryPackage?.takeIf { it.isNotBlank() }?.let(::add)
            resolution.allPackages.forEach { pkg ->
                if (pkg.isNotBlank() && pkg !in this) add(pkg)
            }
        }.take(2)

        for (pkg in candidates) {
            fetchOnlineForPackage(context, pkg)?.let { return it }
        }
        return null
    }

    fun fetchOnlineForPackage(context: Context, packageName: String): ResolvedOriginalIcon? {
        val pkg = packageName.trim()
        if (pkg.isBlank()) return null

        memoryCache.get(pkg)?.let { cached ->
            val bmp = cached.bitmap
            val src = cached.source
            if (bmp != null && src != null && !bmp.isRecycled) {
                return ResolvedOriginalIcon(BitmapDrawable(context.resources, bmp), src, pkg)
            }
            val ageMs = (System.currentTimeMillis() - cached.storedAtMs).coerceAtLeast(0L)
            if (bmp == null && ageMs < NEGATIVE_CACHE_TTL_MS) {
                return null
            }
            memoryCache.remove(pkg)
        }

        readDiskCache(context, pkg)?.let { (bmp, src) ->
            memoryCache.put(pkg, CachedEntry(bmp, src))
            return ResolvedOriginalIcon(BitmapDrawable(context.resources, bmp), src, pkg)
        }

        val fetched = tryYingyongbao(pkg)
            ?: tryWandoujia(pkg)
            ?: tryFDroid(pkg)

        if (fetched != null) {
            val (bytes, bmp, src) = fetched
            memoryCache.put(pkg, CachedEntry(bmp, src))
            writeDiskCache(context, pkg, src, bytes)
            return ResolvedOriginalIcon(BitmapDrawable(context.resources, bmp), src, pkg)
        }

        memoryCache.put(pkg, CachedEntry(null, null, System.currentTimeMillis()))
        return null
    }

    /**
     * Strictly matches the requested package's own JSON object in sj.qq.com HTML so
     * HTTP-200 fallback pages with recommended apps never return an unrelated app's icon.
     */
    internal fun extractYingyongbaoIconUrl(html: String, packageName: String): String? {
        val normalized = html.replace("\\u002F", "/").replace("\\/", "/")
        val escapedPkg = Regex.escape(packageName)
        val pkgThenIcon = Regex(
            """"pkg_name"\s*:\s*"$escapedPkg"[^{}]{0,600}?"icon"\s*:\s*"(https?://pp\.myapp\.com/ma_icon/[^"]+)"""",
        )
        val iconThenPkg = Regex(
            """"icon"\s*:\s*"(https?://pp\.myapp\.com/ma_icon/[^"]+)"[^{}]{0,600}?"pkg_name"\s*:\s*"$escapedPkg"""",
        )
        val raw = pkgThenIcon.find(normalized)?.groupValues?.getOrNull(1)
            ?: iconThenPkg.find(normalized)?.groupValues?.getOrNull(1)
            ?: return null
        return raw.replaceFirst("http://", "https://")
    }

    internal fun extractWandoujiaIconUrl(html: String, packageName: String): String? {
        val normalized = html.replace("\\u002F", "/").replace("\\/", "/")
        val escapedPkg = Regex.escape(packageName)
        val pkgBoundary = """(?<![A-Za-z0-9_.])$escapedPkg(?![A-Za-z0-9_.])"""
        val artworkUrl = """((?i:https?)://(?i:android-artworks\.25pp\.com)/[^"'\s\\<>]+\.(?i:png|webp|jpe?g))"""
        val pkgNearIcon = Regex("""$pkgBoundary[\s\S]{0,1200}?$artworkUrl""")
        val iconNearPkg = Regex("""$artworkUrl[\s\S]{0,1200}?$pkgBoundary""")
        val raw = pkgNearIcon.find(normalized)?.groupValues?.getOrNull(1)
            ?: iconNearPkg.find(normalized)?.groupValues?.getOrNull(1)
            ?: return null
        return raw.replaceFirst("http://", "https://", ignoreCase = true)
    }

    internal fun extractFDroidIconUrl(html: String, packageName: String? = null): String? {
        if (!packageName.isNullOrBlank()) {
            val escapedPkg = Regex.escape(packageName)
            val scoped = Regex(
                """https?://f-droid\.org/repo/$escapedPkg/[^"'\s\\<>]*icon[^"'\s\\<>]*\.(?:png|webp|jpe?g)""",
                RegexOption.IGNORE_CASE,
            )
            return scoped.find(html)?.value?.replaceFirst("http://", "https://")
        }
        return FDROID_ICON_REGEX.find(html)?.value?.replaceFirst("http://", "https://")
    }

    private data class FetchedImage(
        val bytes: ByteArray,
        val bitmap: Bitmap,
        val source: OriginalIconSource,
    )

    private fun tryYingyongbao(pkg: String): FetchedImage? {
        val html = fetchText("https://sj.qq.com/appdetail/${encode(pkg)}") ?: return null
        val iconUrl = extractYingyongbaoIconUrl(html, pkg) ?: return null
        return fetchDecodedImage(iconUrl, OriginalIconSource.YINGYONGBAO)
    }

    private fun tryWandoujia(pkg: String): FetchedImage? {
        val html = fetchText("https://www.wandoujia.com/apps/${encode(pkg)}") ?: return null
        val iconUrl = extractWandoujiaIconUrl(html, pkg) ?: return null
        return fetchDecodedImage(iconUrl, OriginalIconSource.WANDOUJIA)
    }

    private fun tryFDroid(pkg: String): FetchedImage? {
        val html = fetchText("https://f-droid.org/packages/${encode(pkg)}/") ?: return null
        val iconUrl = extractFDroidIconUrl(html, pkg) ?: return null
        return fetchDecodedImage(iconUrl, OriginalIconSource.FDROID)
    }

    private fun fetchDecodedImage(url: String, source: OriginalIconSource): FetchedImage? {
        val bytes = fetchBytes(url, MAX_IMAGE_BYTES, allowTruncation = false) ?: return null
        val bmp = decodeBitmap(bytes) ?: return null
        return FetchedImage(bytes, bmp, source)
    }

    private fun fetchText(url: String): String? {
        val bytes = fetchBytes(url, MAX_HTML_BYTES, allowTruncation = true) ?: return null
        return bytes.toString(Charsets.UTF_8)
    }

    private fun isSafePublicHost(host: String): Boolean {
        if (host.isBlank()) return false
        return runCatching {
            val addresses = InetAddress.getAllByName(host)
            addresses.isNotEmpty() && addresses.all(::isPublicIpAddress)
        }.getOrDefault(false)
    }

    internal fun isPublicIpAddress(addr: InetAddress): Boolean {
        if (addr.isLoopbackAddress ||
            addr.isAnyLocalAddress ||
            addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress ||
            addr.isMulticastAddress
        ) {
            return false
        }
        val bytes = addr.address
        return when (bytes.size) {
            4 -> isPublicIpv4(bytes, 0)
            16 -> isPublicIpv6(bytes)
            else -> false
        }
    }

    private fun isPublicIpv4(bytes: ByteArray, offset: Int): Boolean {
        val b0 = bytes[offset].toInt() and 0xFF
        val b1 = bytes[offset + 1].toInt() and 0xFF
        val b2 = bytes[offset + 2].toInt() and 0xFF
        return when {
            b0 == 0 -> false // 0.0.0.0/8 ("this network")
            b0 == 10 -> false // 10.0.0.0/8 (RFC 1918)
            b0 == 100 && (b1 and 0xC0) == 64 -> false // 100.64.0.0/10 (CGNAT RFC 6598)
            b0 == 127 -> false // 127.0.0.0/8 (loopback)
            b0 == 169 && b1 == 254 -> false // 169.254.0.0/16 (link-local / metadata)
            b0 == 172 && (b1 and 0xF0) == 16 -> false // 172.16.0.0/12 (RFC 1918)
            b0 == 192 && b1 == 0 && b2 == 0 -> false // 192.0.0.0/24 (IETF protocol assignments)
            b0 == 192 && b1 == 0 && b2 == 2 -> false // 192.0.2.0/24 (TEST-NET-1)
            b0 == 192 && b1 == 168 -> false // 192.168.0.0/16 (RFC 1918)
            b0 == 198 && (b1 and 0xFE) == 18 -> false // 198.18.0.0/15 (benchmarking)
            b0 == 198 && b1 == 51 && b2 == 100 -> false // 198.51.100.0/24 (TEST-NET-2)
            b0 == 203 && b1 == 0 && b2 == 113 -> false // 203.0.113.0/24 (TEST-NET-3)
            b0 >= 224 -> false // 224.0.0.0/4 multicast + 240.0.0.0/4 reserved/broadcast
            else -> true
        }
    }

    private fun isPublicIpv6(bytes: ByteArray): Boolean {
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF
        // ULA fc00::/7
        if ((b0 and 0xFE) == 0xFC) return false
        // Link-local fe80::/10 and deprecated site-local fec0::/10
        if (b0 == 0xFE && (b1 and 0xC0) in setOf(0x80, 0xC0)) return false
        // Multicast ff00::/8
        if (b0 == 0xFF) return false
        // Discard-only 100::/64
        if (b0 == 0x01 && b1 == 0x00 && (2..7).all { bytes[it].toInt() == 0 }) return false
        // Documentation 2001:db8::/32
        if (b0 == 0x20 && b1 == 0x01 && b2 == 0x0D && b3 == 0xB8) return false
        // Local-use NAT64 64:ff9b:1::/48 (RFC 8215)
        if (b0 == 0x00 && b1 == 0x64 && b2 == 0xFF && b3 == 0x9B &&
            bytes[4].toInt() == 0 && (bytes[5].toInt() and 0xFF) == 0x01
        ) {
            return false
        }
        // Well-known NAT64 64:ff9b::/96 (RFC 6052) -> validate embedded IPv4
        if (b0 == 0x00 && b1 == 0x64 && b2 == 0xFF && b3 == 0x9B &&
            (4..11).all { bytes[it].toInt() == 0 }
        ) {
            return isPublicIpv4(bytes, 12)
        }
        // IPv4-mapped ::ffff:0:0/96 or IPv4-compatible ::/96
        if ((0..9).all { bytes[it].toInt() == 0 } &&
            ((bytes[10].toInt() == 0 && bytes[11].toInt() == 0) ||
                ((bytes[10].toInt() and 0xFF) == 0xFF && (bytes[11].toInt() and 0xFF) == 0xFF))
        ) {
            return isPublicIpv4(bytes, 12)
        }
        // IPv4-translated ::ffff:0:0:0/96
        if ((0..7).all { bytes[it].toInt() == 0 } &&
            (bytes[8].toInt() and 0xFF) == 0xFF && (bytes[9].toInt() and 0xFF) == 0xFF &&
            bytes[10].toInt() == 0 && bytes[11].toInt() == 0
        ) {
            return isPublicIpv4(bytes, 12)
        }
        return true
    }

    private fun fetchBytes(rawUrl: String, maxBytes: Int, allowTruncation: Boolean): ByteArray? {
        var currentUrl = rawUrl
        var requireHttps = rawUrl.startsWith("https://", ignoreCase = true)
        repeat(4) {
            val parsed = runCatching { URL(currentUrl) }.getOrNull() ?: return null
            if (parsed.protocol != "https" && (requireHttps || parsed.protocol != "http")) return null
            if (!isSafePublicHost(parsed.host)) return null
            val conn = runCatching {
                (parsed.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", USER_AGENT)
                    setRequestProperty("Accept", "*/*")
                }
            }.getOrNull() ?: return null

            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")?.trim()
                    if (location.isNullOrBlank()) return null
                    val nextUrl = runCatching { URL(parsed, location) }.getOrNull() ?: return null
                    if (parsed.protocol == "https") requireHttps = true
                    if (nextUrl.protocol != "https" && (requireHttps || nextUrl.protocol != "http")) return null
                    currentUrl = nextUrl.toString()
                } else if (code in 200..299) {
                    conn.inputStream.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            if (total + n > maxBytes) {
                                if (!allowTruncation) return null
                                val rem = maxBytes - total
                                if (rem > 0) out.write(buf, 0, rem)
                                break
                            }
                            out.write(buf, 0, n)
                            total += n
                        }
                        return out.toByteArray()
                    }
                } else {
                    return null
                }
            } catch (_: Exception) {
                return null
            } finally {
                conn.disconnect()
            }
        }
        return null
    }

    private fun decodeBitmap(bytes: ByteArray): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth < 32 || bounds.outHeight < 32) return@runCatching null
        var sample = 1
        while (bounds.outWidth / sample > MAX_DECODED_ICON_DIM * 2 ||
            bounds.outHeight / sample > MAX_DECODED_ICON_DIM * 2
        ) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            ?.takeIf { it.width >= 32 && it.height >= 32 }
    }.getOrNull()

    private fun cacheDir(context: Context): File =
        File(context.cacheDir, "online_app_icons_v2").apply { if (!exists()) mkdirs() }

    private fun cacheKey(pkg: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(pkg.toByteArray())
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun readDiskCache(context: Context, pkg: String): Pair<Bitmap, OriginalIconSource>? =
        synchronized(diskLock) {
            runCatching {
                val dir = cacheDir(context)
                val key = cacheKey(pkg)
                val imgFile = File(dir, "$key.img")
                val metaFile = File(dir, "$key.src")
                if (!imgFile.isFile || !metaFile.isFile) return@runCatching null
                val srcName = metaFile.readText().trim()
                val source = OriginalIconSource.entries.firstOrNull { it.name == srcName } ?: return@runCatching null
                val bytes = imgFile.readBytes()
                val bmp = decodeBitmap(bytes) ?: return@runCatching null
                bmp to source
            }.getOrNull()
        }

    private fun writeDiskCache(context: Context, pkg: String, source: OriginalIconSource, bytes: ByteArray) {
        synchronized(diskLock) {
            runCatching {
                val dir = cacheDir(context)
                val key = cacheKey(pkg)
                val imgTmp = File.createTempFile("$key.", ".img.tmp", dir)
                val imgFile = File(dir, "$key.img")
                imgTmp.writeBytes(bytes)
                if (!imgTmp.renameTo(imgFile)) {
                    imgTmp.delete()
                    return@runCatching
                }
                val metaTmp = File.createTempFile("$key.", ".src.tmp", dir)
                val metaFile = File(dir, "$key.src")
                metaTmp.writeText(source.name)
                if (!metaTmp.renameTo(metaFile)) {
                    metaTmp.delete()
                }
                trimDiskCacheIfNeeded(dir)
            }
        }
    }

    private fun trimDiskCacheIfNeeded(dir: File) {
        val imgFiles = dir.listFiles { file -> file.isFile && file.name.endsWith(".img") } ?: return
        if (imgFiles.size <= MAX_DISK_CACHE_ENTRIES) return
        val toRemove = imgFiles.size - MAX_DISK_CACHE_ENTRIES
        imgFiles.sortedBy { it.lastModified() }.take(toRemove).forEach { img ->
            val prefix = img.name.removeSuffix(".img")
            img.delete()
            File(dir, "$prefix.src").delete()
        }
    }

    private fun encode(value: String): String =
        runCatching { URLEncoder.encode(value, "UTF-8") }.getOrDefault(value)
}
