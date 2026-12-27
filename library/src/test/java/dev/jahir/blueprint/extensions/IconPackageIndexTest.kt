package dev.jahir.blueprint.extensions

import dev.jahir.blueprint.data.models.IconVariant
import org.junit.Assert.*
import org.junit.Test

class IconPackageIndexTest {
    private val icon = IconVariant("slot", "com.example/com.example.Clock", "clock", "brand_clock")

    @Test fun expandOnlyExactAliasAndPreserveOriginalPackageOrder() {
        val packages = IconPackageIndex(listOf(icon))
        packages.add("clock", "ComponentInfo{zz.clock/.Activity}")
        packages.add("slot", "ComponentInfo{${icon.component}}")
        packages.add("clock", "ComponentInfo{com.example/.Other}")
        packages.add("slot", "ComponentInfo{com.unrelated/.Other}")
        val map = packages.toMap()
        assertEquals(listOf("com.example", "zz.clock"), map["clock"])
        assertEquals(listOf("com.example"), map["brand_clock"])
        assertEquals(listOf("com.unrelated"), map["slot"])
    }

    @Test fun sharedActivityIncludesEverySystemAndNeverLeaksToAnotherActivity() {
        val other = icon.copy(variant = "another_clock")
        val packages = IconPackageIndex(listOf(icon, other))
        packages.add("slot", "ComponentInfo{com.example/com.example.Clock}")
        packages.add("slot", "ComponentInfo{com.other/com.other.Clock}")
        val map = packages.toMap()
        for (key in listOf("clock", "brand_clock", "another_clock")) {
            assertEquals(listOf("com.example"), map[key])
        }
        assertEquals(listOf("com.other"), map["slot"])
    }

    @Test fun packsWithoutAliasesKeepNormalLookups() {
        val packages = IconPackageIndex(emptyList())
        packages.add("clock", "ComponentInfo{com.example/.Clock}")
        packages.add("clock", "ComponentInfo{com.example/.Clock}")
        packages.add("ignored", "ComponentInfo{}")
        packages.add("", "ComponentInfo{com.example/.Clock}")
        assertEquals(mapOf("clock" to listOf("com.example")), packages.toMap())
        assertEquals(
            mapOf("clock" to listOf("com.example/com.example.Clock")),
            packages.toComponentMap()
        )
    }

    @Test fun multiEntryPackageKeepsSeparateComponentsPerDrawable() {
        val index = IconPackageIndex(emptyList())
        index.add("phone", "ComponentInfo{com.android.contacts/com.android.contacts.activities.TwelveKeyDialer}")
        index.add("contacts", "ComponentInfo{com.android.contacts/com.android.contacts.activities.PeopleActivity}")
        assertEquals(listOf("com.android.contacts"), index.toMap()["phone"])
        assertEquals(listOf("com.android.contacts"), index.toMap()["contacts"])
        assertEquals(
            listOf("com.android.contacts/com.android.contacts.activities.TwelveKeyDialer"),
            index.toComponentMap()["phone"]
        )
        assertEquals(
            listOf("com.android.contacts/com.android.contacts.activities.PeopleActivity"),
            index.toComponentMap()["contacts"]
        )
    }

    @Test fun shortcutInfoEntriesDoNotLeakHostPackageOrFakeActivity() {
        val index = IconPackageIndex(emptyList())
        index.add(
            "miui_auto_task",
            "ShortcutInfo{com.miui.securitymanager/com.miui.securitymanager:string/auto_task_main_title}"
        )
        index.add(
            "miui_game_booster",
            "ShortcutInfo{com.miui.securitymanager/shortcut_com_miui_gamebooster}"
        )
        index.add(
            "miui_game_booster",
            "ComponentInfo{com.miui.securityadd/com.miui.gamebooster.GameBoosterLauncherAlias}"
        )
        assertNull(index.toMap()["miui_auto_task"])
        assertNull(index.toComponentMap()["miui_auto_task"])
        assertEquals(listOf("com.miui.securityadd"), index.toMap()["miui_game_booster"])
        assertEquals(
            listOf("com.miui.securityadd/com.miui.gamebooster.GameBoosterLauncherAlias"),
            index.toComponentMap()["miui_game_booster"]
        )
    }

    @Test fun sharedSemanticAliasMapsAllOemComponentsAcrossSystems() {
        val variants = listOf(
            IconVariant("ob_slot_music", "com.miui.player/com.miui.player.Main", "music", "miui_music", "music"),
            IconVariant("ob_slot_music", "com.oppo.music/com.oppo.music.Main", "music", "miui_music", "music"),
            IconVariant("ob_slot_music", "com.miui.player/com.miui.player.Main", "music", "oppo_music", "music"),
            IconVariant("ob_slot_music", "com.oppo.music/com.oppo.music.Main", "music", "oppo_music", "music"),
            IconVariant("ob_slot_video_oppo", "com.heytap.yoli/com.heytap.yoli.Main", "oppo_video", "oppo_video", "video"),
        )
        val index = IconPackageIndex(variants)
        index.add("ob_slot_music", "ComponentInfo{com.miui.player/com.miui.player.Main}")
        index.add("ob_slot_music", "ComponentInfo{com.oppo.music/com.oppo.music.Main}")
        index.add("ob_slot_video_oppo", "ComponentInfo{com.heytap.yoli/com.heytap.yoli.Main}")

        val map = index.toMap()
        assertEquals(listOf("com.miui.player", "com.oppo.music"), map["music"])
        assertEquals(listOf("com.miui.player", "com.oppo.music"), map["miui_music"])
        assertEquals(listOf("com.miui.player", "com.oppo.music"), map["oppo_music"])
        assertEquals(listOf("com.heytap.yoli"), map["oppo_video"])
    }
}
