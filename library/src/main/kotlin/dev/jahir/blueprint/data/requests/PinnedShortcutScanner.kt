package dev.jahir.blueprint.data.requests

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Process as AndroidProcess
import dev.jahir.blueprint.data.models.RequestApp
import dev.jahir.blueprint.extensions.getLocalizedEntryName
import dev.jahir.blueprint.extensions.normalizeComponent
import dev.jahir.blueprint.extensions.normalizeShortcutKey
import dev.jahir.blueprint.extensions.queryIntentActivitiesCompat
import java.io.ByteArrayOutputStream

enum class ShortcutScanSource {
    DUMPSYS_ROOT,
    HIDDEN_MAIN_FALLBACK,
    UNAVAILABLE
}

data class DiscoveredShortcut(
    val packageName: String,
    val shortcutId: String,
    val label: String,
    val targetComponent: String?,
    val hasExplicitComponent: Boolean,
    val bitmapPath: String? = null
)

data class ShortcutScanResult(
    val source: ShortcutScanSource,
    val items: List<DiscoveredShortcut>,
    val errorMessage: String? = null
)

data class ShortcutScanSummary(
    val source: ShortcutScanSource,
    val addedCount: Int,
    val totalFoundCount: Int
)

internal interface ShellCommandRunner {
    fun execText(command: Array<String>, timeoutMs: Long = 20_000L): Pair<Boolean, String>
    fun execBytes(command: Array<String>, timeoutMs: Long = 3_000L, maxBytes: Int = 2 * 1024 * 1024): ByteArray?
}

internal object RootShellCommandRunner : ShellCommandRunner {
    private const val MAX_TEXT_BYTES = 8 * 1024 * 1024

    override fun execText(command: Array<String>, timeoutMs: Long): Pair<Boolean, String> {
        val bytes = execBytes(command, timeoutMs, MAX_TEXT_BYTES) ?: return false to ""
        return true to bytes.toString(Charsets.UTF_8)
    }

    override fun execBytes(command: Array<String>, timeoutMs: Long, maxBytes: Int): ByteArray? {
        var process: Process? = null
        return try {
            process = ProcessBuilder(*command)
                .redirectErrorStream(false)
                .start()
            // Close stdin immediately so su/child commands waiting for EOF never stall.
            runCatching { process.outputStream.close() }
            val out = ByteArrayOutputStream()
            var overflowed = false
            val readerThread = Thread {
                try {
                    process.inputStream.use { input ->
                        val buffer = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            if (total + read > maxBytes) {
                                overflowed = true
                                break
                            }
                            out.write(buffer, 0, read)
                            total += read
                        }
                    }
                } catch (_: Exception) {
                }
            }
            val errThread = Thread {
                try {
                    process.errorStream.use { err ->
                        val sink = ByteArray(1024)
                        while (err.read(sink) > 0) {
                            // Drain stderr so child process cannot block on pipe buffer.
                        }
                    }
                } catch (_: Exception) {
                }
            }
            readerThread.start()
            errThread.start()
            val waiterThread = Thread {
                try {
                    process.waitFor()
                } catch (_: InterruptedException) {
                }
            }
            waiterThread.start()
            waiterThread.join(timeoutMs)
            if (waiterThread.isAlive) {
                terminateProcess(process)
                waiterThread.interrupt()
                readerThread.join(300L)
                errThread.join(300L)
                return null
            }
            readerThread.join(3_000L)
            errThread.join(500L)
            if (readerThread.isAlive || overflowed) {
                terminateProcess(process)
                return null
            }
            if (process.exitValue() == 0) out.toByteArray() else null
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        } catch (_: Exception) {
            null
        } finally {
            process?.let(::terminateProcess)
        }
    }

    private fun terminateProcess(proc: Process) {
        runCatching { proc.inputStream.close() }
        runCatching { proc.errorStream.close() }
        runCatching { proc.outputStream.close() }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                proc.destroyForcibly()
            } else {
                proc.destroy()
            }
        }
    }
}

private val SAFE_SHORTCUT_BITMAP_PATH = Regex(
    "^/data/system_(?:ce|de)/[0-9]+/shortcut_service/bitmaps/[A-Za-z0-9._/-]+(?:\\.(?:png|PNG|webp|WEBP|jpg|JPG|jpeg|JPEG))?$"
)

internal fun sanitizeShortcutBitmapPath(rawPath: String?): String? {
    val path = rawPath?.trim().orEmpty()
    if (path.isEmpty() || ".." in path) return null
    return if (SAFE_SHORTCUT_BITMAP_PATH.matches(path)) path else null
}

internal fun loadRootShortcutBitmap(
    context: Context,
    bitmapPath: String?,
    runner: ShellCommandRunner = RootShellCommandRunner
): Drawable? {
    val safePath = sanitizeShortcutBitmapPath(bitmapPath) ?: return null
    val bytes = runner.execBytes(arrayOf("su", "-c", "cat $safePath 2>/dev/null")) ?: return null
    if (bytes.isEmpty()) return null
    return runCatching {
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        BitmapDrawable(context.resources, bitmap)
    }.getOrNull()
}

internal object PinnedShortcutScanner {

    fun scan(
        context: Context,
        allowHiddenMainFallback: Boolean = false,
        runner: ShellCommandRunner = RootShellCommandRunner
    ): ShortcutScanResult {
        val (ok, output) = runner.execText(
            arrayOf("su", "-c", "(/system/bin/dumpsys shortcut || dumpsys shortcut) 2>/dev/null")
        )
        if (ok && output.isNotBlank() && ("ShortcutInfo" in output || "Shortcuts:" in output)) {
            val currentUserId = runCatching { AndroidProcess.myUid() / 100_000 }.getOrDefault(0)
            val parsed = parseDumpsysShortcut(
                output = output,
                targetUserId = currentUserId,
                excludePackage = context.packageName,
            )
            return ShortcutScanResult(ShortcutScanSource.DUMPSYS_ROOT, parsed)
        }
        if (allowHiddenMainFallback) {
            val hidden = scanHiddenMainActivities(context)
            return ShortcutScanResult(ShortcutScanSource.HIDDEN_MAIN_FALLBACK, hidden)
        }
        return ShortcutScanResult(ShortcutScanSource.UNAVAILABLE, emptyList())
    }

    /**
     * Non-root fallback enabled by `<queries><intent><action android:name="android.intent.action.MAIN"/></intent></queries>`.
     * Finds exported ACTION_MAIN activities that do not declare CATEGORY_LAUNCHER.
     */
    internal fun scanHiddenMainActivities(context: Context): List<DiscoveredShortcut> {
        val pm = context.packageManager
        val launcherComponents = buildSet {
            for (category in listOf(Intent.CATEGORY_LAUNCHER, Intent.CATEGORY_LEANBACK_LAUNCHER)) {
                runCatching {
                    pm.queryIntentActivitiesCompat(
                        Intent(Intent.ACTION_MAIN).addCategory(category),
                        PackageManager.GET_RESOLVED_FILTER
                    )
                }.getOrDefault(emptyList()).forEach { ri ->
                    normalizeComponent("${ri.activityInfo.packageName}/${ri.activityInfo.name}")
                        ?.let(::add)
                }
            }
        }

        val allMain = runCatching {
            pm.queryIntentActivitiesCompat(
                Intent(Intent.ACTION_MAIN),
                PackageManager.GET_RESOLVED_FILTER
            )
        }.getOrDefault(emptyList())

        val seen = LinkedHashSet<String>()
        val results = ArrayList<DiscoveredShortcut>()
        for (ri in allMain) {
            val ai = ri.activityInfo ?: continue
            if (!ai.exported) continue
            val pkg = ai.packageName
            if (pkg == context.packageName) continue
            val component = normalizeComponent("$pkg/${ai.name}") ?: continue
            if (component in launcherComponents || !seen.add(component)) continue

            val fallbackLabel = runCatching {
                ri.loadLabel(pm).toString()
            }.getOrDefault("").ifBlank { pkg }
            val label = context.getLocalizedEntryName(ri, fallbackLabel).ifBlank { fallbackLabel }

            results.add(
                DiscoveredShortcut(
                    packageName = pkg,
                    shortcutId = ai.name.substringAfterLast('.'),
                    label = label,
                    targetComponent = component,
                    hasExplicitComponent = true
                )
            )
        }
        return results
    }
}

private const val SHORTCUT_FLAG_PINNED = 1L shl 1
private const val SHORTCUT_FLAG_DISABLED = 1L shl 6

private val USER_HEADER_REGEX = Regex("^\\s*User:?\\s*(\\d+)\\b")
private val PACKAGE_HEADER_REGEX = Regex("^\\s*Package:\\s*([A-Za-z0-9_.]+)\\b")
private val SHORTCUT_INFO_START_REGEX = Regex("ShortcutInfo\\s*\\{")
private val SHORTCUT_ID_REGEX = Regex(
    "\\bid=(.+?)(?=,\\s*(?:flags|packageName|activity|shortLabel)=|\\}|\\r?\\n|$)"
)
private val FLAGS_HEX_REGEX = Regex("\\bflags=0x([0-9a-fA-F]+)")
private val FLAGS_DEC_REGEX = Regex("\\bflags=([0-9]+)\\b")
private val FLAGS_BRACKET_REGEX = Regex("\\bflags=(?:(?:0x[0-9a-fA-F]+|[0-9]+)\\s*)?\\[([^\\]]*)\\]")
private val PACKAGE_NAME_REGEX = Regex("\\bpackageName=([A-Za-z0-9_.]+)")
private val SHORT_LABEL_REGEX = Regex(
    "\\bshortLabel=(.+?)(?=,\\s*(?:resId|resName|titleRes|shortLabelResId|shortLabelResName|longLabel|disabledMessage|categories|persons|intent|intents|extras|rank|lastChanged|timestamp|flags|icon|iconRes|bitmapPath|locusId)=|\\}|\\r?\\n|$)"
)
private val LONG_LABEL_REGEX = Regex(
    "\\blongLabel=(.+?)(?=,\\s*(?:resId|resName|longLabelResId|longLabelResName|disabledMessage|categories|persons|intent|intents|extras|rank|lastChanged|timestamp|flags|icon|iconRes|bitmapPath|locusId)=|\\}|\\r?\\n|$)"
)
private val INTENT_FIELD_REGEX = Regex("\\bintents?\\s*=")
private val INTENT_CMP_REGEX = Regex("\\bcmp=([A-Za-z0-9_.]+/[A-Za-z0-9_.$]+)")
private val ACTIVITY_COMP_INFO_REGEX = Regex("\\bactivity=ComponentInfo\\{([A-Za-z0-9_.]+/[A-Za-z0-9_.$]+)\\}")
private val ACTIVITY_PLAIN_REGEX = Regex("\\bactivity=([A-Za-z0-9_.]+/[A-Za-z0-9_.$]+)")
private val BITMAP_PATH_REGEX = Regex("\\bbitmapPath=([^,\\}\\s]+)")

private fun parseShortcutFlags(text: String): Pair<Boolean, Boolean> {
    val flagsMask = FLAGS_HEX_REGEX.find(text)?.groupValues?.get(1)?.toLongOrNull(16)
        ?: FLAGS_DEC_REGEX.find(text)?.groupValues?.get(1)?.toLongOrNull()
    val flagsBracket = FLAGS_BRACKET_REGEX.find(text)?.groupValues?.get(1).orEmpty()

    val isPinned = (flagsMask != null && (flagsMask and SHORTCUT_FLAG_PINNED) != 0L) ||
        flagsBracket.contains("Pin", ignoreCase = true) ||
        "isPinned=true" in text
    val isDisabled = (flagsMask != null && (flagsMask and SHORTCUT_FLAG_DISABLED) != 0L) ||
        flagsBracket.contains("Dis", ignoreCase = true) ||
        "isEnabled=false" in text
    return isPinned to isDisabled
}

/**
 * Parses `dumpsys shortcut` output into discovered pinned shortcuts for user 0 (or single-user output).
 * Pure function so it can be unit-tested on JVM without Android framework dependencies.
 */
internal fun parseDumpsysShortcut(
    output: String,
    targetUserId: Int = 0,
    excludePackage: String? = null
): List<DiscoveredShortcut> {
    if (output.isBlank()) return emptyList()

    val results = ArrayList<DiscoveredShortcut>()
    val seen = LinkedHashSet<Pair<String, String>>()
    var currentUserId: Int? = null
    var currentPackage: String? = null
    val block = StringBuilder()
    var inShortcutBlock = false

    fun flushBlock() {
        if (!inShortcutBlock || block.isEmpty()) return
        val text = block.toString()
        block.setLength(0)
        inShortcutBlock = false

        if (currentUserId != null && currentUserId != targetUserId) return

        val shortcutId = SHORTCUT_ID_REGEX.find(text)?.groupValues?.get(1)?.trim().orEmpty()
        if (shortcutId.isEmpty()) return

        val pkg = PACKAGE_NAME_REGEX.find(text)?.groupValues?.get(1)?.trim()
            ?: currentPackage?.trim()
            ?: return
        if (pkg.isEmpty() || pkg == excludePackage) return

        val (isPinned, isDisabled) = parseShortcutFlags(text)
        if (!isPinned || isDisabled) return

        if (!seen.add(pkg to shortcutId)) return

        val hasIntentField = INTENT_FIELD_REGEX.containsMatchIn(text)
        val intentCmp = INTENT_CMP_REGEX.findAll(text).lastOrNull()?.groupValues?.get(1)
        val activityCmp = ACTIVITY_COMP_INFO_REGEX.find(text)?.groupValues?.get(1)
            ?: ACTIVITY_PLAIN_REGEX.find(text)?.groupValues?.get(1)

        // When explicit intent(s) are present without cmp=, the shortcut uses an implicit action/data
        // intent; `activity=` only identifies the host launcher entry, not a dedicated target activity.
        val resolvedComponent = normalizeComponent(intentCmp)
            ?: if (!hasIntentField) normalizeComponent(activityCmp) else null
        val hasExplicitComponent = resolvedComponent != null

        val rawLabel = SHORT_LABEL_REGEX.find(text)?.groupValues?.get(1)?.trim()
            ?.takeUnless { it == "null" || it.isEmpty() }
            ?: LONG_LABEL_REGEX.find(text)?.groupValues?.get(1)?.trim()
                ?.takeUnless { it == "null" || it.isEmpty() }
            ?: shortcutId
        val label = rawLabel.removeSurrounding("\"").trim().ifBlank { shortcutId }

        val bitmapPath = sanitizeShortcutBitmapPath(
            BITMAP_PATH_REGEX.find(text)?.groupValues?.get(1)
        )

        results.add(
            DiscoveredShortcut(
                packageName = pkg,
                shortcutId = shortcutId,
                label = label,
                targetComponent = resolvedComponent,
                hasExplicitComponent = hasExplicitComponent,
                bitmapPath = bitmapPath
            )
        )
    }

    for (line in output.lineSequence()) {
        val userMatch = USER_HEADER_REGEX.find(line)
        if (userMatch != null) {
            flushBlock()
            currentUserId = userMatch.groupValues[1].toIntOrNull()
            currentPackage = null
            continue
        }
        val pkgMatch = PACKAGE_HEADER_REGEX.find(line)
        if (pkgMatch != null) {
            flushBlock()
            currentPackage = pkgMatch.groupValues[1]
            continue
        }
        val trimmed = line.trimStart()
        val shortcutMatch = SHORTCUT_INFO_START_REGEX.find(trimmed)
        if (shortcutMatch != null) {
            flushBlock()
            inShortcutBlock = true
            block.append(trimmed.substring(shortcutMatch.range.first))
        } else if (inShortcutBlock) {
            // Stop block on new top-level section headers or blank lines inside package dumps
            if (trimmed.startsWith("Package:") ||
                trimmed.startsWith("Launcher:") ||
                trimmed.startsWith("Shortcuts:") ||
                trimmed.isEmpty()
            ) {
                flushBlock()
            } else {
                block.append('\n').append(trimmed)
                if (trimmed == "}") {
                    flushBlock()
                }
            }
        }
    }
    flushBlock()
    return results
}

/**
 * Converts discovered shortcuts to unthemed [RequestApp] items against [themedEntries].
 * Checks both ComponentInfo ("pkg/fullActivity") and optional ShortcutInfo ("ShortcutInfo{pkg/id}").
 *
 * When a shortcut's resolved component matches a host launcher entry in [launcherComponents]
 * or is shared by multiple discovered shortcuts, it cannot be uniquely represented by that
 * ComponentInfo and falls back to its own `ShortcutInfo{pkg/id}` identity.
 */
internal fun filterUnthemedShortcuts(
    discovered: List<DiscoveredShortcut>,
    themedEntries: Set<String>,
    selfPackageName: String? = null,
    launcherComponents: Set<String> = emptySet()
): List<RequestApp> {
    val normalizedLauncherComponents = launcherComponents.mapNotNull { normalizeComponent(it) }.toSet()
    val componentCounts = discovered
        .mapNotNull { it.targetComponent?.let(::normalizeComponent) }
        .groupingBy { it }
        .eachCount()

    val result = ArrayList<RequestApp>()
    for (item in discovered) {
        if (item.packageName == selfPackageName) continue
        val shortcutKey = normalizeShortcutKey(item.packageName, item.shortcutId)
        val rawComp = item.targetComponent?.let { normalizeComponent(it) }
        val isAmbiguousComp = rawComp != null && (
            rawComp in normalizedLauncherComponents ||
                (componentCounts[rawComp] ?: 0) > 1
            )
        val effectiveComp = if (isAmbiguousComp) null else rawComp

        if (effectiveComp != null && effectiveComp in themedEntries) continue
        if (shortcutKey != null && shortcutKey in themedEntries) continue

        val componentValue = effectiveComp ?: shortcutKey ?: "${item.packageName}/${item.shortcutId}"
        val resolvedPkg = if (effectiveComp != null) {
            effectiveComp.substringBefore('/').ifBlank { item.packageName }
        } else {
            item.packageName
        }
        val formattedName = item.label.trim().replace(Regex("\\s+"), " ").ifBlank { item.shortcutId }

        result.add(
            RequestApp(
                name = formattedName,
                packageName = resolvedPkg,
                component = componentValue,
                shortcutId = item.shortcutId,
                isShortcut = true,
                hasExplicitComponent = effectiveComp != null,
                bitmapPath = item.bitmapPath
            )
        )
    }
    return result
}
