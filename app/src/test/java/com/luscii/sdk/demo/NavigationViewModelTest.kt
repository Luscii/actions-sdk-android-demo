package com.luscii.sdk.demo

import org.junit.Assert.assertEquals
import org.junit.Test

class NavigationViewModelTest {

    @Test
    fun `the back stack starts at Login`() {
        assertEquals(listOf(Login), NavigationViewModel().backStack.toList())
    }
}
