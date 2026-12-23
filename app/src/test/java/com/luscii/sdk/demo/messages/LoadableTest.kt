package com.luscii.sdk.demo.messages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test

class LoadableTest {
    @Test
    fun `map transforms the value of Loaded`() {
        val loaded: Loadable<Int> = Loadable.Loaded(2)

        assertEquals(Loadable.Loaded("2"), loaded.map { it.toString() })
    }

    @Test
    fun `map passes Loading through without transforming`() {
        val loading: Loadable<Int> = Loadable.Loading
        var transformed = false

        val mapped = loading.map { transformed = true; it.toString() }

        assertSame(Loadable.Loading, mapped)
        assertFalse(transformed)
    }

    @Test
    fun `map passes Failed through unchanged without transforming`() {
        val failed: Loadable<Int> = Loadable.Failed("IOException: offline")
        var transformed = false

        val mapped = failed.map { transformed = true; it.toString() }

        assertSame(failed, mapped)
        assertFalse(transformed)
    }
}
