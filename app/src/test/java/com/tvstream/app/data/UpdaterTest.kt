package com.tvstream.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    @Test fun newerVersions() {
        assertTrue(Updater.isNewer("v1.2.1", "1.2.0"))
        assertTrue(Updater.isNewer("v1.10.0", "1.9.9"))
        assertTrue(Updater.isNewer("2.0", "1.9.9"))
    }

    @Test fun sameOrOlder() {
        assertFalse(Updater.isNewer("v1.2.0", "1.2.0"))
        assertFalse(Updater.isNewer("v1.1.9", "1.2.0"))
        assertFalse(Updater.isNewer("1.2", "1.2.0"))
    }
}
