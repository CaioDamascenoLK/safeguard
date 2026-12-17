package safeguard.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionsTest {
    @Test fun comparesTagsWithCurrentVersion() {
        assertTrue(Versions.isNewer("v1.0.7", "1.0.6"))
        assertTrue(Versions.isNewer("v1.1.0", "1.0.42"))
        assertFalse(Versions.isNewer("v1.0.6", "1.0.6"))
        assertFalse(Versions.isNewer("v1.0.5", "1.0.6"))
        assertFalse(Versions.isNewer("lixo", "1.0.6"))
    }
}
