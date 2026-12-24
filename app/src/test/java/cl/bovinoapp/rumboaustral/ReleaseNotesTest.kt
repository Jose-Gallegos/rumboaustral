package cl.bovinoapp.rumboaustral

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseNotesTest {
    @Test fun freshInstall() = assertFalse(showReleaseNotes(100, 100, 0, 3))
    @Test fun upgradeFromLegacy() = assertTrue(showReleaseNotes(100, 200, 0, 3))
    @Test fun alreadyRead() = assertFalse(showReleaseNotes(100, 200, 3, 3))
    @Test fun nextUpgrade() = assertTrue(showReleaseNotes(100, 300, 3, 4))
}
