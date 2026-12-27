package dev.jahir.blueprint.data.viewmodels

import dev.jahir.blueprint.data.models.RequestApp
import dev.jahir.blueprint.data.requests.apptracker.selectAppTrackerIconUploadTargets
import dev.jahir.blueprint.data.requests.apptracker.selectAppTrackerMetadataTargets
import dev.jahir.blueprint.data.requests.formatAppFilterItem
import dev.jahir.blueprint.data.requests.formatEmailAppEntry
import dev.jahir.blueprint.data.requests.resolveRequestDrawableBaseName
import dev.jahir.blueprint.data.requests.resolveRequestIconFileName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiEntryRequestTest {

    @Test
    fun finalizeRequestAppsPreservesDistinctEntriesInSamePackage() {
        val phone = RequestApp(
            name = "Phone",
            packageName = "com.android.contacts",
            component = "com.android.contacts/com.android.contacts.activities.TwelveKeyDialer"
        )
        val contacts = RequestApp(
            name = "Contacts",
            packageName = "com.android.contacts",
            component = "com.android.contacts/com.android.contacts.activities.PeopleActivity"
        )
        val duplicateShorthand = RequestApp(
            name = "Contacts",
            packageName = "com.android.contacts",
            component = "com.android.contacts/.activities.PeopleActivity"
        )

        val result = finalizeRequestApps(listOf(phone, contacts, duplicateShorthand))

        assertEquals(listOf(contacts, phone), result)
    }

    @Test
    fun finalizeRequestAppsSortsIdenticalLabelsDeterministicallyByComponent() {
        val second = RequestApp("Tools", "com.example.app", "com.example.app/com.example.app.BActivity")
        val first = RequestApp("Tools", "com.example.app", "com.example.app/com.example.app.AActivity")

        val result = finalizeRequestApps(listOf(second, first))

        assertEquals(listOf(first, second), result)
    }

    @Test
    fun selectAppTrackerIconUploadTargetsDeduplicatesByPackage() {
        val phone = RequestApp(
            name = "Phone",
            packageName = "com.android.contacts",
            component = "com.android.contacts/com.android.contacts.activities.TwelveKeyDialer"
        )
        val contacts = RequestApp(
            name = "Contacts",
            packageName = "com.android.contacts",
            component = "com.android.contacts/com.android.contacts.activities.PeopleActivity"
        )
        val notes = RequestApp(
            name = "Notes",
            packageName = "com.miui.notes",
            component = "com.miui.notes/com.miui.notes.ui.NotesListActivity"
        )

        val targets = selectAppTrackerIconUploadTargets(listOf(phone, contacts, notes))

        assertEquals(listOf(phone, notes), targets)
    }

    @Test
    fun shortcutExportAnnotatesShortcutIdAndIsolatesPerComponentFilenames() {
        val minors = RequestApp(
            name = "未成年人模式",
            packageName = "com.miui.greenguard",
            component = "com.miui.greenguard/com.miui.minors.feature.presentation.ui.guide.GuideHomePageActivity"
        )
        val guardianShortcut = RequestApp(
            name = "家人守护",
            packageName = "com.miui.greenguard",
            component = "com.miui.greenguard/com.miui.greenguard.ui.MainActivity",
            shortcutId = "com.miui.greenguard",
            isShortcut = true,
            hasExplicitComponent = true
        )
        val implicitShortcut = RequestApp(
            name = "快捷网页",
            packageName = "com.example.web",
            component = "ShortcutInfo{com.example.web/web_home}",
            shortcutId = "web_home",
            isShortcut = true,
            hasExplicitComponent = false
        )

        val finalized = finalizeRequestApps(listOf(minors, guardianShortcut, implicitShortcut))
        assertEquals(3, finalized.size)

        val minorsBase = resolveRequestDrawableBaseName(minors)
        val guardianBase = resolveRequestDrawableBaseName(guardianShortcut)
        assertTrue(minorsBase.isNotBlank())
        assertTrue(guardianBase.isNotBlank())
        assertNotEquals(minorsBase, guardianBase)

        val minorsFile = resolveRequestIconFileName(minors, minorsBase, uploadToRequestManager = true, hasDuplicatePackage = true)
        val guardianFile = resolveRequestIconFileName(guardianShortcut, guardianBase, uploadToRequestManager = true, hasDuplicatePackage = true)
        assertNotEquals(minorsFile, guardianFile)

        val guardianXml = formatAppFilterItem(guardianShortcut, guardianBase)
        assertTrue(guardianXml.contains("Shortcut: com.miui.greenguard"))
        assertTrue(guardianXml.contains("ComponentInfo{com.miui.greenguard/com.miui.greenguard.ui.MainActivity}"))

        val implicitXml = formatAppFilterItem(implicitShortcut, resolveRequestDrawableBaseName(implicitShortcut))
        assertTrue(implicitXml.contains("Shortcut: web_home"))
        assertTrue(implicitXml.contains("ShortcutInfo{com.example.web/web_home}"))

        val guardianEmail = formatEmailAppEntry(guardianShortcut)
        assertTrue(guardianEmail.contains("ShortcutId: <b>com.miui.greenguard</b>"))

        val appTrackerMetadata = selectAppTrackerMetadataTargets(listOf(minors, guardianShortcut, implicitShortcut))
        assertEquals(listOf(minors, guardianShortcut), appTrackerMetadata)

        val appTrackerIcons = selectAppTrackerIconUploadTargets(listOf(guardianShortcut, minors))
        assertEquals(listOf(minors), appTrackerIcons)
    }
}
