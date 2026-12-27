package dev.jahir.blueprint.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComponentNameTest {

    @Test
    fun normalizeComponentExpandsShorthandAndRejectsMalformed() {
        assertEquals(
            "com.android.calendar/com.android.calendar.AllInOneActivity",
            normalizeComponent("com.android.calendar/.AllInOneActivity")
        )
        assertEquals(
            "com.android.contacts/com.android.contacts.activities.TwelveKeyDialer",
            normalizeComponent("  com.android.contacts/com.android.contacts.activities.TwelveKeyDialer  ")
        )
        assertNull(normalizeComponent(null))
        assertNull(normalizeComponent(""))
        assertNull(normalizeComponent("com.android.contacts/"))
        assertNull(normalizeComponent("/.MainActivity"))
        assertNull(normalizeComponent("com.android.contacts/a/b"))
    }

    @Test
    fun parseAppFilterComponentExtractsAndNormalizes() {
        assertEquals(
            "com.android.contacts/com.android.contacts.activities.PeopleActivity",
            parseAppFilterComponent("ComponentInfo{com.android.contacts/com.android.contacts.activities.PeopleActivity}")
        )
        assertEquals(
            "com.android.calendar/com.android.calendar.AllInOneActivity",
            parseAppFilterComponent("ComponentInfo{com.android.calendar/.AllInOneActivity}")
        )
        assertNull(parseAppFilterComponent(":LAUNCHER_ACTION_APP_DRAWER"))
        assertNull(parseAppFilterComponent("ComponentInfo{}"))
        assertNull(parseAppFilterComponent("com.android.contacts/.PeopleActivity"))
    }

    @Test
    fun shortActivityNameTrimsMatchingPackagePrefix() {
        assertEquals(
            ".activities.PeopleActivity",
            shortActivityName(
                "com.android.contacts",
                "com.android.contacts/com.android.contacts.activities.PeopleActivity"
            )
        )
        assertEquals(
            "com.oneplus.contacts.activities.OPPeopleActivity",
            shortActivityName(
                "com.android.contacts",
                "com.android.contacts/com.oneplus.contacts.activities.OPPeopleActivity"
            )
        )
    }

    @Test
    fun parseAppFilterShortcutAndEntrySupportOptionalShortcutSyntax() {
        assertEquals(
            "ShortcutInfo{com.xiaomi.aiasst.vision/IntentAiTranslateServiceActivity}",
            parseAppFilterShortcut("ShortcutInfo{com.xiaomi.aiasst.vision/IntentAiTranslateServiceActivity}")
        )
        assertEquals(
            "ShortcutInfo{com.example.web/web_home}",
            parseAppFilterEntry("ShortcutInfo{com.example.web/web_home}")
        )
        assertEquals(
            "com.miui.greenguard/com.miui.greenguard.ui.MainActivity",
            parseAppFilterEntry("ComponentInfo{com.miui.greenguard/.ui.MainActivity}")
        )
        assertNull(parseAppFilterShortcut("ComponentInfo{com.miui.greenguard/.ui.MainActivity}"))
        assertNull(parseAppFilterShortcut("ShortcutInfo{com.miui.greenguard/}"))
    }
}
