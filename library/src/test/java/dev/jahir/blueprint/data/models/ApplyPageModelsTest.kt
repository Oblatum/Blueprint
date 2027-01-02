package dev.jahir.blueprint.data.models

import dev.jahir.blueprint.R
import dev.jahir.blueprint.extensions.matchDefaultLauncher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApplyPageModelsTest {

    @Test
    fun colorOsLauncherMetadataMatchesOplusUxDesign() {
        assertEquals("coloros", Launcher.COLOROS.key)
        assertEquals("ColorOS", Launcher.COLOROS.appName)
        assertTrue(Launcher.COLOROS.isActuallySupported)
        assertTrue(Launcher.COLOROS.showOnlyIfInstalled)
        assertTrue(Launcher.COLOROS.hasPackage("com.oplus.uxdesign"))
        assertFalse(Launcher.COLOROS.isSystemIconModule())
        assertEquals(R.string.apply_desc_coloros, Launcher.COLOROS.supportedApplyDescriptionRes())
        assertEquals(R.string.apply_desc_hyperchanger, Launcher.HYPERCHANGER.supportedApplyDescriptionRes())
        assertEquals(R.string.apply_desc_gip, Launcher.GIP.supportedApplyDescriptionRes())
        assertEquals(R.string.apply_desc_launcher, Launcher.NOVA.supportedApplyDescriptionRes())
    }

    @Test
    fun colorOsPromotesToHeroWhenDetectedAsDefaultLauncher() {
        val groups = buildApplyPageGroups(
            launchers = listOf(
                Launcher.COLOROS to true,
                Launcher.NOVA to true,
                Launcher.HYPERCHANGER to false,
                Launcher.GIP to false,
                Launcher.LAWNCHAIR to false,
            ),
            defaultLauncher = Launcher.COLOROS,
        )

        assertEquals(Launcher.COLOROS, groups.hero)
        assertEquals(listOf(Launcher.NOVA), groups.secondaryInstalled)
        assertEquals(listOf(Launcher.LAWNCHAIR), groups.thirdPartyLaunchers)
    }

    @Test
    fun colorOsStaysHiddenFromUninstalledThirdPartyWhenNotPresent() {
        val groups = buildApplyPageGroups(
            launchers = listOf(
                Launcher.NOVA to false,
                Launcher.LAWNCHAIR to false,
            ),
            defaultLauncher = null,
        )

        assertNull(groups.hero)
        assertFalse(Launcher.COLOROS in groups.thirdPartyLaunchers)
    }

    @Test
    fun matchDefaultLauncherMapsColorOsHomePackagesOnlyWhenUxDesignInstalled() {
        val withColorOs = listOf(
            Launcher.COLOROS to true,
            Launcher.NOVA to true,
        )
        assertEquals(Launcher.COLOROS, matchDefaultLauncher("com.android.launcher", withColorOs))
        assertEquals(Launcher.COLOROS, matchDefaultLauncher("com.oppo.launcher", withColorOs))
        assertEquals(Launcher.NOVA, matchDefaultLauncher("com.teslacoilsw.launcher", withColorOs))

        val withoutColorOs = listOf(
            Launcher.COLOROS to false,
            Launcher.NOVA to true,
        )
        assertNull(matchDefaultLauncher("com.android.launcher", withoutColorOs))
        assertNull(matchDefaultLauncher("com.oppo.launcher", withoutColorOs))
        assertNull(matchDefaultLauncher(null, withColorOs))
    }
}
