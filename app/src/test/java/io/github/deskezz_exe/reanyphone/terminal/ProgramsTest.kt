package io.github.deskezz_exe.reanyphone.terminal

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgramsTest {
    private val names = setOf("hyperframes", "hyperframes-localize-fonts", "node", "node-gyp", "yt-dlp", "cowsay")

    @Test
    fun helperBesideItsMainCommandIsLeftOut() {
        assertTrue(Programs.isHelper("hyperframes-localize-fonts", names))
        assertTrue(Programs.isHelper("node-gyp", names))
    }

    @Test
    fun mainCommandsAndLoneHyphenatedNamesStay() {
        assertFalse(Programs.isHelper("hyperframes", names))
        assertFalse(Programs.isHelper("cowsay", names))
        // No "yt" command, so yt-dlp is a program of its own.
        assertFalse(Programs.isHelper("yt-dlp", names))
    }
}
