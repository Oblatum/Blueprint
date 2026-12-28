package dev.jahir.blueprint.data.requests

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinnedShortcutScannerTest {

    private val sampleDumpsys = """
        Shortcuts:
          User: 0
            Package: com.xiaomi.aiasst.vision  UID: 1000
              Shortcuts:
                ShortcutInfo {id=IntentAiTranslateServiceActivity, flags=0x882 [Pin, Rsrc], packageName=com.xiaomi.aiasst.vision, activity=null, shortLabel=翻译, shortLabelResId=0x7f130061, longLabel=null, intents=[Intent { act=android.intent.action.VIEW cmp=com.xiaomi.aiasst.vision/.intent.DesktopShortcutRouterActivity (has extras) }], iconRes=2131755008[com.xiaomi.aiasst.vision:mipmap/ic_xiaoai]}
                ShortcutInfo {id=dynamic_unused, flags=0x801 [Dyn, Rsrc], packageName=com.xiaomi.aiasst.vision, shortLabel=动态未固定, intents=[Intent { act=android.intent.action.VIEW cmp=com.xiaomi.aiasst.vision/.ui.MainActivity }]}
            Package: com.miui.greenguard  UID: 10234
              Shortcuts:
                ShortcutInfo {id=com.miui.greenguard, flags=0x884 [Pin, File], packageName=com.miui.greenguard, activity=ComponentInfo{com.miui.greenguard/com.miui.greenguard.ui.MainActivity}, shortLabel=家人守护, intent=Intent { act=android.intent.action.MAIN cmp=com.miui.greenguard/.ui.MainActivity }, bitmapPath=/data/system_ce/0/shortcut_service/bitmaps/com.miui.greenguard/1700000000000.png}
                ShortcutInfo {id=disabled_shortcut, flags=0x8c2 [Pin, Dis], packageName=com.miui.greenguard, shortLabel=已禁用, intent=Intent { act=android.intent.action.MAIN cmp=com.miui.greenguard/.ui.EntranceActivity }}
            Package: com.example.web  UID: 10300
              Shortcuts:
                ShortcutInfo {id=web_home, flags=0x802 [Pin], packageName=com.example.web, activity=null, shortLabel=快捷网页, intent=Intent { act=android.intent.action.VIEW dat=https://example.com }, bitmapPath=/data/system_ce/0/shortcut_service/bitmaps/../evil;rm -rf.png}
          User: 999
            Package: com.example.dual  UID: 99910301
              Shortcuts:
                ShortcutInfo {id=dual_pin, flags=0x802 [Pin], packageName=com.example.dual, shortLabel=双开快捷方式, intent=Intent { act=android.intent.action.MAIN cmp=com.example.dual/.MainActivity }}
    """.trimIndent()

    @Test
    fun parseDumpsysShortcutExtractsOnlyEnabledPinnedUserZeroShortcuts() {
        val items = parseDumpsysShortcut(sampleDumpsys, targetUserId = 0)
        assertEquals(3, items.size)

        val translate = items[0]
        assertEquals("com.xiaomi.aiasst.vision", translate.packageName)
        assertEquals("IntentAiTranslateServiceActivity", translate.shortcutId)
        assertEquals("翻译", translate.label)
        assertEquals(
            "com.xiaomi.aiasst.vision/com.xiaomi.aiasst.vision.intent.DesktopShortcutRouterActivity",
            translate.targetComponent
        )
        assertTrue(translate.hasExplicitComponent)
        assertNull(translate.bitmapPath)

        val guardian = items[1]
        assertEquals("com.miui.greenguard", guardian.packageName)
        assertEquals("com.miui.greenguard", guardian.shortcutId)
        assertEquals("家人守护", guardian.label)
        assertEquals(
            "com.miui.greenguard/com.miui.greenguard.ui.MainActivity",
            guardian.targetComponent
        )
        assertTrue(guardian.hasExplicitComponent)
        assertEquals(
            "/data/system_ce/0/shortcut_service/bitmaps/com.miui.greenguard/1700000000000.png",
            guardian.bitmapPath
        )

        val web = items[2]
        assertEquals("com.example.web", web.packageName)
        assertEquals("web_home", web.shortcutId)
        assertEquals("快捷网页", web.label)
        assertNull(web.targetComponent)
        assertFalse(web.hasExplicitComponent)
        assertNull(web.bitmapPath)
    }

    @Test
    fun filterUnthemedShortcutsMatchesExactComponentOrShortcutKeyWithoutPackageCollision() {
        val discovered = parseDumpsysShortcut(sampleDumpsys, targetUserId = 0)

        // Having only GuideHomePageActivity themed for com.miui.greenguard must NOT hide MainActivity shortcut.
        val minorsOnlyThemed = setOf(
            "com.miui.greenguard/com.miui.minors.feature.presentation.ui.guide.GuideHomePageActivity"
        )
        val unthemed1 = filterUnthemedShortcuts(discovered, minorsOnlyThemed)
        assertEquals(3, unthemed1.size)
        assertTrue(unthemed1.any { it.component == "com.miui.greenguard/com.miui.greenguard.ui.MainActivity" })
        assertTrue(unthemed1.all { it.isShortcut })

        // Once MainActivity and ShortcutInfo{com.example.web/web_home} are added, only Translate remains.
        val expandedThemed = minorsOnlyThemed + setOf(
            "com.miui.greenguard/com.miui.greenguard.ui.MainActivity",
            "ShortcutInfo{com.example.web/web_home}"
        )
        val unthemed2 = filterUnthemedShortcuts(discovered, expandedThemed)
        assertEquals(1, unthemed2.size)
        assertEquals("com.xiaomi.aiasst.vision", unthemed2.first().packageName)
        assertEquals("IntentAiTranslateServiceActivity", unthemed2.first().shortcutId)
    }

    @Test
    fun sanitizeShortcutBitmapPathRejectsUnsafePaths() {
        assertEquals(
            "/data/system_ce/0/shortcut_service/bitmaps/com.miui.greenguard/12345.png",
            sanitizeShortcutBitmapPath("/data/system_ce/0/shortcut_service/bitmaps/com.miui.greenguard/12345.png")
        )
        assertNull(sanitizeShortcutBitmapPath("/data/system_ce/0/shortcut_service/bitmaps/../secret.png"))
        assertNull(sanitizeShortcutBitmapPath("/etc/passwd"))
        assertNull(sanitizeShortcutBitmapPath("/data/system_ce/0/shortcut_service/bitmaps/a.png;id"))
    }

    @Test
    fun parseDumpsysShortcutSupportsMultilineAospFormatWithResId() {
        val multilineDump = """
            User: 0
              Package: com.miui.greenguard  UID: 10234
                Shortcuts:
                  ShortcutInfo {id=com.miui.greenguard, flags=0x884 [Pin, File]
                    packageName=com.miui.greenguard
                    activity=ComponentInfo{com.miui.greenguard/com.miui.greenguard.ui.MainActivity}
                    shortLabel=家人守护, resId=0x7f12016e[app_name]
                    longLabel=null, resId=0x00[null]
                    intent=Intent { act=android.intent.action.MAIN flg=0x10000000 cmp=com.miui.greenguard/.ui.MainActivity }
                    bitmapPath=/data/system_ce/0/shortcut_service/bitmaps/com.miui.greenguard/1700000000001.png
                  }
        """.trimIndent()

        val items = parseDumpsysShortcut(multilineDump, targetUserId = 0)
        assertEquals(1, items.size)
        assertEquals("家人守护", items.first().label)
        assertEquals("com.miui.greenguard/com.miui.greenguard.ui.MainActivity", items.first().targetComponent)
        assertEquals(
            "/data/system_ce/0/shortcut_service/bitmaps/com.miui.greenguard/1700000000001.png",
            items.first().bitmapPath
        )
    }

    @Test
    fun parseDumpsysShortcutSupportsFlagsWithoutHexPrefixAndActivityFallback() {
        val dump = """
            User: 0
              Package: com.miui.greenguard
                ShortcutInfo {id=com.miui.greenguard, flags=[Pinned, File], activity=ComponentInfo{com.miui.greenguard/com.miui.greenguard.ui.MainActivity}, shortLabel=家人守护}
        """.trimIndent()

        val items = parseDumpsysShortcut(dump, targetUserId = 0)
        assertEquals(1, items.size)
        assertEquals("com.miui.greenguard/com.miui.greenguard.ui.MainActivity", items.first().targetComponent)
        assertEquals("家人守护", items.first().label)
    }

    @Test
    fun parseDumpsysShortcutSupportsRealAospConcatenatedReadableFlagsAndBitmask() {
        val realAospDump = """
            Shortcuts:
              User: 0
                Packages:
                  Package: com.xiaomi.aiasst.vision [user 0]
                    Shortcuts:
                      ShortcutInfo {id=IntentAiTranslateServiceActivity, flags=0x882 [PinIc-rStr]
                        packageName=com.xiaomi.aiasst.vision
                        activity=null
                        shortLabel=翻译, resId=2131951713[com.xiaomi.aiasst.vision:string/ai_translate]
                        longLabel=null, resId=0[null]
                        intents=[Intent { act=android.intent.action.VIEW flg=0x10000000 cmp=com.xiaomi.aiasst.vision/.intent.DesktopShortcutRouterActivity (has extras) }/PersistableBundle[...]]
                        iconRes=2131755008[com.xiaomi.aiasst.vision:mipmap/ic_xiaoai], bitmapPath=null
                      }
                      ShortcutInfo {id=dynamic_only, flags=0x881 [DynIc-rStr]
                        packageName=com.xiaomi.aiasst.vision
                        shortLabel=仅动态
                      }
                  Package: com.miui.greenguard [user 0]
                    Shortcuts:
                      ShortcutInfo {id=com.miui.greenguard, flags=0x28a [PinIc-fIc-aStr]
                        packageName=com.miui.greenguard
                        activity=ComponentInfo{com.miui.greenguard/com.miui.greenguard.ui.MainActivity}
                        shortLabel=家人守护, resId=0[null]
                        intents=[Intent { act=android.intent.action.MAIN cmp=com.miui.greenguard/.ui.MainActivity }/null]
                        iconRes=0[null], bitmapPath=/data/system_ce/0/shortcut_service/bitmaps/com.miui.greenguard/1700000000000.png
                      }
                      ShortcutInfo {id=disabled_pin, flags=0x2ca [DisPinIc-fIc-aStr]
                        packageName=com.miui.greenguard
                        shortLabel=已禁用快捷方式
                      }
                  Package: com.example.legacy [user 0]
                    Shortcuts:
                      ShortcutInfo {id=legacy_bitmask_only, flags=0x2 [P]
                        packageName=com.example.legacy
                        shortLabel=旧版标志
                        intents=[Intent { cmp=com.example.legacy/.Splash }, Intent { cmp=com.example.legacy/.Target }]
                      }
        """.trimIndent()

        val items = parseDumpsysShortcut(realAospDump, targetUserId = 0)
        assertEquals(3, items.size)

        assertEquals("IntentAiTranslateServiceActivity", items[0].shortcutId)
        assertEquals("翻译", items[0].label)
        assertEquals(
            "com.xiaomi.aiasst.vision/com.xiaomi.aiasst.vision.intent.DesktopShortcutRouterActivity",
            items[0].targetComponent
        )

        assertEquals("com.miui.greenguard", items[1].shortcutId)
        assertEquals("家人守护", items[1].label)
        assertEquals(
            "/data/system_ce/0/shortcut_service/bitmaps/com.miui.greenguard/1700000000000.png",
            items[1].bitmapPath
        )

        assertEquals("legacy_bitmask_only", items[2].shortcutId)
        assertEquals("com.example.legacy/com.example.legacy.Target", items[2].targetComponent)
    }

    @Test
    fun implicitIntentShortcutsDoNotInheritHostLauncherActivity() {
        val securityManagerDump = """
            Shortcuts:
              User: 0
                Packages:
                  Package: com.miui.securitymanager [user 0]
                    Shortcuts:
                      ShortcutInfo {id=shortcut_com_miui_gamebooster, flags=0x882 [PinIc-rStr]
                        packageName=com.miui.securitymanager
                        activity=ComponentInfo{com.miui.securitymanager/com.miui.securitymain.SCMainEntryActivity}
                        shortLabel=游戏加速
                        intents=[Intent { act=com.miui.gamebooster.action.ACCESS_MAINACTIVITY flg=0x10000000 }/null]
                      }
                      ShortcutInfo {id=com.miui.securitymanager:string/auto_task_main_title, flags=0x882 [PinIc-rStr]
                        packageName=com.miui.securitymanager
                        activity=ComponentInfo{com.miui.securitymanager/com.miui.securitymain.SCMainEntryActivity}
                        shortLabel=自动任务
                        intents=[Intent { act=miui.intent.action.POWER_AUTO_TASK flg=0x10000000 }/null]
                      }
        """.trimIndent()

        val discovered = parseDumpsysShortcut(securityManagerDump, targetUserId = 0)
        assertEquals(2, discovered.size)
        assertTrue(discovered.all { it.targetComponent == null && !it.hasExplicitComponent })

        val themedEntries = setOf(
            "com.miui.securitymanager/com.miui.securitymain.SCMainEntryActivity"
        )
        val unthemed = filterUnthemedShortcuts(
            discovered = discovered,
            themedEntries = themedEntries,
            launcherComponents = themedEntries
        )
        assertEquals(2, unthemed.size)
        assertEquals(
            setOf(
                "ShortcutInfo{com.miui.securitymanager/shortcut_com_miui_gamebooster}",
                "ShortcutInfo{com.miui.securitymanager/com.miui.securitymanager:string/auto_task_main_title}"
            ),
            unthemed.map { it.component }.toSet()
        )
        assertTrue(unthemed.all { it.isShortcut && !it.hasExplicitComponent })
    }

    @Test
    fun hostLauncherOrSharedRouterComponentDowngradesToShortcutInfoKey() {
        val discovered = listOf(
            DiscoveredShortcut(
                packageName = "com.miui.securitymanager",
                shortcutId = "shortcut_com_miui_gamebooster",
                label = "游戏加速",
                targetComponent = "com.miui.securitymanager/com.miui.securitymain.SCMainEntryActivity",
                hasExplicitComponent = true
            ),
            DiscoveredShortcut(
                packageName = "com.miui.securitymanager",
                shortcutId = "com.miui.securitymanager:string/auto_task_main_title",
                label = "自动任务",
                targetComponent = "com.miui.securitymanager/com.miui.securitymain.SCMainEntryActivity",
                hasExplicitComponent = true
            ),
            DiscoveredShortcut(
                packageName = "com.xiaomi.aiasst.vision",
                shortcutId = "translate",
                label = "翻译",
                targetComponent = "com.xiaomi.aiasst.vision/com.xiaomi.aiasst.vision.RouterActivity",
                hasExplicitComponent = true
            ),
            DiscoveredShortcut(
                packageName = "com.xiaomi.aiasst.vision",
                shortcutId = "subtitle",
                label = "AI字幕",
                targetComponent = "com.xiaomi.aiasst.vision/com.xiaomi.aiasst.vision.RouterActivity",
                hasExplicitComponent = true
            ),
            DiscoveredShortcut(
                packageName = "com.miui.greenguard",
                shortcutId = "com.miui.greenguard",
                label = "家人守护",
                targetComponent = "com.miui.greenguard/com.miui.greenguard.ui.MainActivity",
                hasExplicitComponent = true
            )
        )

        val themedEntries = setOf(
            "com.miui.securitymanager/com.miui.securitymain.SCMainEntryActivity",
            "com.xiaomi.aiasst.vision/com.xiaomi.aiasst.vision.RouterActivity",
            "ShortcutInfo{com.miui.securitymanager/shortcut_com_miui_gamebooster}",
            "com.miui.greenguard/com.miui.greenguard.ui.MainActivity"
        )
        val launcherComponents = setOf(
            "com.miui.securitymanager/com.miui.securitymain.SCMainEntryActivity",
            "com.miui.greenguard/com.miui.minors.feature.presentation.ui.guide.GuideHomePageActivity"
        )

        val unthemed = filterUnthemedShortcuts(
            discovered = discovered,
            themedEntries = themedEntries,
            launcherComponents = launcherComponents
        )

        // gamebooster is explicitly themed via ShortcutInfo; guardian is themed via non-launcher MainActivity;
        // auto_task, translate, and subtitle must remain unthemed and keyed by ShortcutInfo.
        assertEquals(3, unthemed.size)
        assertEquals(
            setOf(
                "ShortcutInfo{com.miui.securitymanager/com.miui.securitymanager:string/auto_task_main_title}",
                "ShortcutInfo{com.xiaomi.aiasst.vision/translate}",
                "ShortcutInfo{com.xiaomi.aiasst.vision/subtitle}"
            ),
            unthemed.map { it.component }.toSet()
        )
        assertTrue(unthemed.all { it.isShortcut && !it.hasExplicitComponent })
    }
}
