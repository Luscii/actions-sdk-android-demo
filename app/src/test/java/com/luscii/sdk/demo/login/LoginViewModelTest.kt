package com.luscii.sdk.demo.login

import androidx.lifecycle.viewModelScope
import com.luscii.sdk.Luscii
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class LoginViewModelTest {
    private val luscii = mockk<Luscii>()
    private val destination = LoginState.LoggedIn.Destination.Actions

    @Before
    fun setUp() {
        // Runs nothing until a test advances it, so a test can look at the state in between.
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `a login that throws shows the failure and keeps showing it`() = runTest {
        coEvery { luscii.authenticate(any()) } throws IOException("offline")
        val viewModel = LoginViewModel(luscii)

        viewModel.login(destination)
        advanceUntilIdle()

        assertEquals(LoginState.Failed("IOException: offline"), viewModel.uiState.value)
    }

    @Test
    fun `a wrong key shows the error and keeps showing it`() = runTest {
        coEvery { luscii.authenticate(any()) } returns Luscii.AuthenticateResult.Invalid
        val viewModel = LoginViewModel(luscii)

        viewModel.login(destination)
        advanceUntilIdle()

        assertEquals(LoginState.Error, viewModel.uiState.value)
    }

    @Test
    fun `a new attempt hides the failure of the previous one while it runs`() = runTest {
        coEvery { luscii.authenticate(any()) } throws IOException("offline")
        val viewModel = LoginViewModel(luscii)
        viewModel.login(destination)
        advanceUntilIdle()

        viewModel.login(destination)

        assertEquals(LoginState.LoggingIn, viewModel.uiState.value)
    }

    @Test
    fun `a login after a failed one opens the destination`() = runTest {
        coEvery { luscii.authenticate(any()) } throws IOException("offline")
        val viewModel = LoginViewModel(luscii)
        viewModel.login(destination)
        advanceUntilIdle()
        coEvery { luscii.authenticate(any()) } returns Luscii.AuthenticateResult.Success(mustAcceptDisclaimer = false)

        viewModel.login(destination)
        runCurrent()

        assertEquals(LoginState.LoggedIn(destination), viewModel.uiState.value)
    }

    @Test
    fun `a successful login opens the destination`() = runTest {
        coEvery { luscii.authenticate(any()) } returns Luscii.AuthenticateResult.Success(mustAcceptDisclaimer = false)
        val viewModel = LoginViewModel(luscii)

        viewModel.login(destination)
        runCurrent()

        assertEquals(LoginState.LoggedIn(destination), viewModel.uiState.value)
    }

    @Test
    fun `the state is reset after a successful login, so that the next login opens the destination again`() = runTest {
        coEvery { luscii.authenticate(any()) } returns Luscii.AuthenticateResult.Success(mustAcceptDisclaimer = false)
        val viewModel = LoginViewModel(luscii)

        viewModel.login(destination)
        advanceUntilIdle()

        assertEquals(LoginState.NotLoggedIn, viewModel.uiState.value)
    }

    @Test
    fun `a login that is cancelled is not shown as a failure`() = runTest {
        coEvery { luscii.authenticate(any()) } coAnswers { awaitCancellation() }
        val viewModel = LoginViewModel(luscii)
        viewModel.login(destination)
        runCurrent()

        // As when the screen is closed while the login runs.
        viewModel.viewModelScope.cancel()
        advanceUntilIdle()

        assertEquals(LoginState.LoggingIn, viewModel.uiState.value)
    }
}
