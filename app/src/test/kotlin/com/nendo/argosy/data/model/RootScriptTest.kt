package com.nendo.argosy.data.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RootScriptTest {
    @Test
    fun `root scripts are unavailable to kaegr release and debug packages`() {
        RootScript.entries.forEach { script ->
            assertFalse(script.isAvailableForPackage("com.nendo.argosy.kaegr"))
            assertFalse(script.isAvailableForPackage("com.nendo.argosy.kaegr.debug"))
        }
    }

    @Test
    fun `root scripts remain available to upstream packages`() {
        RootScript.entries.forEach { script ->
            assertTrue(script.isAvailableForPackage("com.nendo.argosy"))
            assertTrue(script.isAvailableForPackage("com.nendo.argosy.debug"))
        }
    }
}
