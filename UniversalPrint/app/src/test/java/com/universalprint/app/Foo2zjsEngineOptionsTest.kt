package com.universalprint.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Foo2zjsEngineOptionsTest {
    @Test
    fun acceptsOnlyDocumentedModelSelectors() {
        listOf("-z0", "-z1", "-z2", "-z3").forEach {
            assertTrue(isSupportedFoo2zjsModelOption(it))
        }
        listOf("", "-z4", "-P", "-L0", "z2", "-z2 -L0").forEach {
            assertFalse(isSupportedFoo2zjsModelOption(it))
        }
    }
}
