package io.github.deskezz_exe.reanyphone.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionsTest {

    @Test
    fun `app version codes match the build script`() {
        assertEquals(100_001, Versions.appCode("0.1.0-alpha.1"))
        assertEquals(100_001, Versions.appCode("v0.1.0-alpha.1"))
        assertEquals(100_302, Versions.appCode("0.1.0-beta.2"))
        assertEquals(100_999, Versions.appCode("0.1.0"))
        assertEquals(12_003_999, Versions.appCode("1.20.3"))
        assertNull(Versions.appCode("env-v3"))
        assertNull(Versions.appCode("0.1.0-alpha.0"))
    }

    @Test
    fun `pre-releases come before their release`() {
        assertTrue(Versions.isNewer("0.3.0-rc.3", "0.3.0-rc.2"))
        assertTrue(Versions.isNewer("0.3.0", "0.3.0-rc.9"))
        assertTrue(Versions.isNewer("0.3.0-rc.10", "0.3.0-rc.9"))
        assertTrue(Versions.isNewer("0.3.0-rc.1", "0.3.0-beta.5"))
        assertTrue(Versions.isNewer("2.6.1", "2.5.1"))
        assertTrue(Versions.isNewer("2.10.0", "2.9.9"))
        assertFalse(Versions.isNewer("2.5.1", "2.5.1"))
        assertFalse(Versions.isNewer("0.3.0-rc.2", "0.3.0"))
    }
}
