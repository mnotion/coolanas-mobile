package com.coolanas.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArgonappSessionRestoreTest {
    @Test
    fun cachedUserIdDoesNotPermitProfileLookupBeforeSessionRestore() {
        assertFalse(shouldLoadArgonappProfile("cached-user-id", sessionAuthenticated = false))
    }

    @Test
    fun restoredSessionAllowsProfileLookup() {
        assertTrue(shouldLoadArgonappProfile("cached-user-id", sessionAuthenticated = true))
    }

    @Test
    fun profileLookupRequiresAUserId() {
        assertFalse(shouldLoadArgonappProfile(null, sessionAuthenticated = true))
        assertFalse(shouldLoadArgonappProfile("", sessionAuthenticated = true))
    }
}
