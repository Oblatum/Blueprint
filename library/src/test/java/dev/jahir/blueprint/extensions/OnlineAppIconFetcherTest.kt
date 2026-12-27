package dev.jahir.blueprint.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class OnlineAppIconFetcherTest {

    @Test
    fun yingyongbaoMatchesExactPackageOnly() {
        val html = """
            {"itemData":[{"pkg_name":"com.tencent.tmgp.sgame","name":"王者荣耀","icon":"http://pp.myapp.com/ma_icon/0/icon_12127266_1790125396/256"}]}
        """.trimIndent()

        assertEquals(
            "https://pp.myapp.com/ma_icon/0/icon_12127266_1790125396/256",
            OnlineAppIconFetcher.extractYingyongbaoIconUrl(html, "com.tencent.tmgp.sgame"),
        )
        // Must NOT match recommended app icon when requested package isn't listed
        assertNull(
            OnlineAppIconFetcher.extractYingyongbaoIconUrl(html, "com.teamspeak.ts3client"),
        )
    }

    @Test
    fun wandoujiaVerifiesExactPackageBoundary() {
        val html = """
            <div data-pkg="com.tencent.mm"><img src="https://android-artworks.25pp.com/fs08/2025/01/01/icon_mm.png"/></div>
        """.trimIndent()
        assertEquals(
            "https://android-artworks.25pp.com/fs08/2025/01/01/icon_mm.png",
            OnlineAppIconFetcher.extractWandoujiaIconUrl(html, "com.tencent.mm"),
        )
        assertNull(
            OnlineAppIconFetcher.extractWandoujiaIconUrl(html, "com.other.unlisted"),
        )
        // Sibling package name must not match a prefix query
        val siblingHtml = """
            <div data-pkg="com.tencent.mm.lite"><img src="https://android-artworks.25pp.com/fs08/2025/01/01/icon_lite.png"/></div>
        """.trimIndent()
        assertNull(
            OnlineAppIconFetcher.extractWandoujiaIconUrl(siblingHtml, "com.tencent.mm"),
        )
        // Case mismatch must not match
        assertNull(
            OnlineAppIconFetcher.extractWandoujiaIconUrl(html, "com.tencent.MM"),
        )
    }

    @Test
    fun publicIpFilterBlocksPrivateAndSpecialRanges() {
        val blocked = listOf(
            "0.0.0.0",
            "0.1.2.3",
            "10.0.0.1",
            "100.64.0.1",
            "100.127.255.254",
            "127.0.0.1",
            "169.254.169.254",
            "172.16.0.1",
            "192.0.0.1",
            "192.0.2.1",
            "192.168.1.1",
            "198.18.0.1",
            "198.51.100.1",
            "203.0.113.1",
            "224.0.0.1",
            "240.0.0.1",
            "255.255.255.255",
            "::1",
            "fc00::1",
            "fd12:3456:789a::1",
            "fe80::1",
            "2001:db8::1",
            "64:ff9b::10.0.0.1",
            "64:ff9b::169.254.169.254",
            "64:ff9b:1::1",
            "::ffff:127.0.0.1",
            "::ffff:100.64.0.1",
        )
        for (ip in blocked) {
            assertFalse("Expected $ip to be blocked", OnlineAppIconFetcher.isPublicIpAddress(InetAddress.getByName(ip)))
        }
        val allowed = listOf(
            "1.1.1.1",
            "8.8.8.8",
            "100.63.255.255",
            "100.128.0.1",
            "220.181.38.148",
            "2606:4700:4700::1111",
            "64:ff9b::8.8.8.8",
        )
        for (ip in allowed) {
            assertTrue("Expected $ip to be allowed", OnlineAppIconFetcher.isPublicIpAddress(InetAddress.getByName(ip)))
        }
    }

    @Test
    fun fdroidExtractsRepoIcon() {
        val html = """<img src="https://f-droid.org/repo/org.schabi.newpipe/en-US/icon_abc.png">"""
        assertEquals(
            "https://f-droid.org/repo/org.schabi.newpipe/en-US/icon_abc.png",
            OnlineAppIconFetcher.extractFDroidIconUrl(html, "org.schabi.newpipe"),
        )
        assertNull(
            OnlineAppIconFetcher.extractFDroidIconUrl(html, "org.other.unrelated"),
        )
    }

    @Test
    fun escapedSlashesHandledInYingyongbao() {
        val yyb = """{"pkg_name":"com.demo.app","icon":"http:\/\/pp.myapp.com\u002Fma_icon\/0\/123\/256"}"""
        assertEquals(
            "https://pp.myapp.com/ma_icon/0/123/256",
            OnlineAppIconFetcher.extractYingyongbaoIconUrl(yyb, "com.demo.app"),
        )
    }
}
