package com.yavqo.helloworld

import com.yavqo.helloworld.update.isNewerVersion
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateVersionTest {

    @Test
    fun `patch bump is newer`() {
        assertTrue(isNewerVersion("0.0.2", "0.0.1"))
    }

    @Test
    fun `same version is not newer`() {
        assertFalse(isNewerVersion("0.0.1", "0.0.1"))
    }

    @Test
    fun `older version is not newer`() {
        assertFalse(isNewerVersion("0.0.1", "0.0.2"))
    }

    @Test
    fun `double digit segments compare numerically`() {
        assertTrue(isNewerVersion("0.0.10", "0.0.9"))
        assertFalse(isNewerVersion("0.0.9", "0.0.10"))
    }

    @Test
    fun `missing segments count as zero`() {
        assertTrue(isNewerVersion("0.1", "0.0.99"))
        assertFalse(isNewerVersion("1.0", "1.0.0"))
    }

    @Test
    fun `major and minor bumps are newer`() {
        assertTrue(isNewerVersion("1.0.0", "0.9.9"))
        assertTrue(isNewerVersion("0.10.0", "0.9.0"))
    }

    @Test
    fun `pre-release suffix keeps the numeric comparison`() {
        assertTrue(isNewerVersion("0.0.2-beta", "0.0.1"))
        assertFalse(isNewerVersion("0.0.1-beta", "0.0.1"))
    }

    @Test
    fun `unparseable versions are treated as zero`() {
        assertFalse(isNewerVersion("abc", "0.0.1"))
    }
}
