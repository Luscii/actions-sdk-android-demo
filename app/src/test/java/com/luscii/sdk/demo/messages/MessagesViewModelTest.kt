package com.luscii.sdk.demo.messages

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.viewModelScope
import com.luscii.sdk.Luscii
import com.luscii.sdk.actions.ActionFlowResult
import com.luscii.sdk.messaging.Message
import com.luscii.sdk.messaging.MessagePage
import com.luscii.sdk.messaging.MessagingAvailability
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class MessagesViewModelTest {
    private val luscii = mockk<Luscii>()
    private val availability = mockk<MessagingAvailability>()

    private val newest = message()
    private val older = message()
    private val firstHistory = MessagesState.History(listOf(newest, older), hasNextPage = true)

    @Before
    fun setUp() {
        // Runs nothing until a test advances it, so a test can look at the state in between.
        Dispatchers.setMain(StandardTestDispatcher())

        coEvery { luscii.getMessagingAvailability() } returns availability
        coEvery { luscii.getTodayUnreadMessageCount() } returns 3
        coEvery { luscii.getMessages(1, 5) } returns page(newest, older, hasNextPage = true)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `opening the screen loads the availability, today's unread count and page 1 with a page size of 5`() = runTest {
        val viewModel = MessagesViewModel(luscii)
        advanceUntilIdle()

        assertEquals(
            MessagesState(
                availability = Loadable.Loaded(availability),
                todayUnreadCount = Loadable.Loaded(3),
                history = Loadable.Loaded(firstHistory),
            ),
            viewModel.uiState.value,
        )
        coVerify(exactly = 1) { luscii.getMessages(any(), any()) }
        coVerify(exactly = 1) { luscii.getMessages(1, 5) }
    }

    @Test
    fun `opening the screen marks no messages as read`() = runTest {
        // A working mark call, so a mark call would get through and be counted.
        coEvery { luscii.markMessagesAsRead(any()) } just Runs

        MessagesViewModel(luscii)
        advanceUntilIdle()

        coVerify(exactly = 0) { luscii.markMessagesAsRead(any()) }
    }

    @Test
    fun `a failing availability shows the error, and the count and the messages still load`() = runTest {
        coEvery { luscii.getMessagingAvailability() } throws IOException("offline")

        val state = loadedViewModel().uiState.value

        assertEquals(Loadable.Failed("IOException: offline"), state.availability)
        assertEquals(Loadable.Loaded(3), state.todayUnreadCount)
        assertEquals(Loadable.Loaded(firstHistory), state.history)
    }

    @Test
    fun `a failing unread count shows the error, and the availability and the messages still load`() = runTest {
        coEvery { luscii.getTodayUnreadMessageCount() } throws IllegalStateException("no patient account")

        val state = loadedViewModel().uiState.value

        assertEquals(Loadable.Loaded(availability), state.availability)
        assertEquals(Loadable.Failed("IllegalStateException: no patient account"), state.todayUnreadCount)
        assertEquals(Loadable.Loaded(firstHistory), state.history)
    }

    @Test
    fun `failing messages show the error, and the availability and the count still load`() = runTest {
        coEvery { luscii.getMessages(1, 5) } throws IllegalArgumentException("bad page")

        val state = loadedViewModel().uiState.value

        assertEquals(Loadable.Loaded(availability), state.availability)
        assertEquals(Loadable.Loaded(3), state.todayUnreadCount)
        assertEquals(Loadable.Failed("IllegalArgumentException: bad page"), state.history)
    }

    @Test
    fun `loading older messages appends page 2 and then page 3`() = runTest {
        val third = message()
        val fourth = message()
        coEvery { luscii.getMessages(2, 5) } returns page(third, hasNextPage = true)
        coEvery { luscii.getMessages(3, 5) } returns page(fourth, hasNextPage = false)
        val viewModel = loadedViewModel()

        viewModel.loadOlder()
        assertTrue(viewModel.history.isLoadingOlder)
        advanceUntilIdle()

        assertEquals(MessagesState.History(listOf(newest, older, third), hasNextPage = true), viewModel.history)

        viewModel.loadOlder()
        advanceUntilIdle()

        assertEquals(
            MessagesState.History(listOf(newest, older, third, fourth), hasNextPage = false),
            viewModel.history,
        )
    }

    @Test
    fun `loading older messages does nothing when there is no next page`() = runTest {
        coEvery { luscii.getMessages(1, 5) } returns page(newest, older, hasNextPage = false)
        val viewModel = loadedViewModel()
        val loaded = viewModel.uiState.value

        viewModel.loadOlder()
        advanceUntilIdle()

        coVerify(exactly = 0) { luscii.getMessages(2, any()) }
        assertEquals(loaded, viewModel.uiState.value)
    }

    @Test
    fun `loading older messages does nothing while older messages are loading`() = runTest {
        val third = message()
        coEvery { luscii.getMessages(2, 5) } returns page(third, hasNextPage = true)
        val viewModel = loadedViewModel()

        viewModel.loadOlder()
        viewModel.loadOlder()
        advanceUntilIdle()

        coVerify(exactly = 1) { luscii.getMessages(2, 5) }
        coVerify(exactly = 0) { luscii.getMessages(3, any()) }
        assertEquals(MessagesState.History(listOf(newest, older, third), hasNextPage = true), viewModel.history)
    }

    @Test
    fun `loading older messages does nothing while the history is refreshing`() = runTest {
        val viewModel = loadedViewModel()

        viewModel.refreshHistory()
        viewModel.loadOlder()
        advanceUntilIdle()

        coVerify(exactly = 0) { luscii.getMessages(2, any()) }
        assertEquals(firstHistory, viewModel.history)
    }

    @Test
    fun `a failing older page keeps the messages and the next page, and shows the error`() = runTest {
        coEvery { luscii.getMessages(2, 5) } throws IOException("timeout")
        val viewModel = loadedViewModel()

        viewModel.loadOlder()
        advanceUntilIdle()

        assertEquals(
            MessagesState.History(
                listOf(newest, older),
                hasNextPage = true,
                isLoadingOlder = false,
                olderError = "IOException: timeout",
            ),
            viewModel.history,
        )
    }

    @Test
    fun `loading older messages after a failure asks for the same page again and clears the error`() = runTest {
        val third = message()
        coEvery { luscii.getMessages(2, 5) } throws IOException("timeout") andThen page(third, hasNextPage = false)
        val viewModel = loadedViewModel()
        viewModel.loadOlder()
        advanceUntilIdle()

        viewModel.loadOlder()
        assertNull(viewModel.history.olderError)
        advanceUntilIdle()

        coVerify(exactly = 2) { luscii.getMessages(2, 5) }
        assertEquals(MessagesState.History(listOf(newest, older, third), hasNextPage = false), viewModel.history)
    }

    @Test
    fun `loading older messages leaves out a message that is shown already`() = runTest {
        // A message that arrived after page 1 moved older, the last message of page 1, to page 2.
        val oldest = message()
        coEvery { luscii.getMessages(2, 5) } returns page(older, oldest, hasNextPage = false)
        val viewModel = loadedViewModel()

        viewModel.loadOlder()
        advanceUntilIdle()

        assertEquals(listOf(newest, older, oldest), viewModel.history.messages)
    }

    @Test
    fun `refreshing the history loads page 1 again in place of the loaded messages`() = runTest {
        val sentSinceThen = message()
        coEvery { luscii.getMessages(2, 5) } returns page(message(), hasNextPage = true)
        val viewModel = loadedViewModel()
        viewModel.loadOlder()
        advanceUntilIdle()
        coEvery { luscii.getMessages(1, 5) } returns page(sentSinceThen, newest, hasNextPage = true)

        viewModel.refreshHistory()
        assertEquals(Loadable.Loading, viewModel.uiState.value.history)
        advanceUntilIdle()

        assertEquals(MessagesState.History(listOf(sentSinceThen, newest), hasNextPage = true), viewModel.history)
        coVerify(exactly = 2) { luscii.getMessages(1, 5) }
    }

    @Test
    fun `refreshing the history clears the selection`() = runTest {
        val viewModel = loadedViewModel()
        viewModel.toggleSelected(messageId())

        viewModel.refreshHistory()
        advanceUntilIdle()

        assertEquals(emptySet<Message.Id>(), viewModel.uiState.value.selectedIds)
    }

    @Test
    fun `loading older messages after a refresh asks for page 2 again`() = runTest {
        coEvery { luscii.getMessages(2, 5) } returns page(message(), hasNextPage = true)
        coEvery { luscii.getMessages(3, 5) } returns page(message(), hasNextPage = true)
        val viewModel = loadedViewModel()
        viewModel.loadOlder()
        advanceUntilIdle()
        viewModel.loadOlder()
        advanceUntilIdle()

        viewModel.refreshHistory()
        advanceUntilIdle()
        viewModel.loadOlder()
        advanceUntilIdle()

        coVerifyOrder {
            luscii.getMessages(1, 5)
            luscii.getMessages(2, 5)
            luscii.getMessages(3, 5)
            luscii.getMessages(1, 5)
            luscii.getMessages(2, 5)
        }
        coVerify(exactly = 0) { luscii.getMessages(4, any()) }
    }

    @Test
    fun `refreshing the history drops an older page that is still loading`() = runTest {
        val olderPage = CompletableDeferred<MessagePage>()
        coEvery { luscii.getMessages(2, 5) } coAnswers { olderPage.await() }
        val viewModel = loadedViewModel()
        viewModel.loadOlder()
        advanceUntilIdle()
        coVerify(exactly = 1) { luscii.getMessages(2, 5) }

        viewModel.refreshHistory()
        olderPage.complete(page(message(), hasNextPage = false))
        advanceUntilIdle()

        assertEquals(firstHistory, viewModel.history)
    }

    @Test
    fun `refreshing the availability drops a load that is still running`() = runTest {
        val slowAnswer = CompletableDeferred<MessagingAvailability>()
        coEvery { luscii.getMessagingAvailability() } coAnswers { slowAnswer.await() }
        val viewModel = MessagesViewModel(luscii)
        advanceUntilIdle()

        val newer = mockk<MessagingAvailability>()
        coEvery { luscii.getMessagingAvailability() } returns newer
        viewModel.refreshAvailability()
        advanceUntilIdle()
        slowAnswer.complete(availability)
        advanceUntilIdle()

        assertEquals(Loadable.Loaded(newer), viewModel.uiState.value.availability)
    }

    @Test
    fun `refreshing today's unread count drops a load that is still running`() = runTest {
        val slowAnswer = CompletableDeferred<Int>()
        coEvery { luscii.getTodayUnreadMessageCount() } coAnswers { slowAnswer.await() }
        val viewModel = MessagesViewModel(luscii)
        advanceUntilIdle()

        coEvery { luscii.getTodayUnreadMessageCount() } returns 0
        viewModel.refreshTodayUnreadCount()
        advanceUntilIdle()
        slowAnswer.complete(3)
        advanceUntilIdle()

        assertEquals(Loadable.Loaded(0), viewModel.uiState.value.todayUnreadCount)
    }

    @Test
    fun `sending passes the text of the field unchanged`() = runTest {
        coEvery { luscii.sendMessage(any()) } just Runs
        val viewModel = loadedViewModel()
        viewModel.messageFieldState.setTextAndPlaceCursorAtEnd("  Hello,\n  care team  ")

        viewModel.send()
        advanceUntilIdle()

        coVerify(exactly = 1) { luscii.sendMessage("  Hello,\n  care team  ") }
    }

    @Test
    fun `a sent message clears the field, succeeds and loads page 1 again`() = runTest {
        val sent = message()
        coEvery { luscii.sendMessage(any()) } just Runs
        val viewModel = loadedViewModel()
        coEvery { luscii.getMessages(1, 5) } returns page(sent, newest, older, hasNextPage = true)
        viewModel.messageFieldState.setTextAndPlaceCursorAtEnd("Hello")

        viewModel.send()
        assertEquals(Operation.Running, viewModel.uiState.value.sending)
        advanceUntilIdle()

        assertEquals("", viewModel.messageFieldState.text.toString())
        assertEquals(Operation.Succeeded, viewModel.uiState.value.sending)
        assertEquals(MessagesState.History(listOf(sent, newest, older), hasNextPage = true), viewModel.history)
        coVerify(exactly = 2) { luscii.getMessages(1, 5) }
    }

    @Test
    fun `a sent message whose reload fails still counts as sent, and the messages show the error`() = runTest {
        coEvery { luscii.sendMessage(any()) } just Runs
        val viewModel = loadedViewModel()
        coEvery { luscii.getMessages(1, 5) } throws IOException("offline")
        viewModel.messageFieldState.setTextAndPlaceCursorAtEnd("Hello")

        viewModel.send()
        advanceUntilIdle()

        assertEquals("", viewModel.messageFieldState.text.toString())
        assertEquals(Operation.Succeeded, viewModel.uiState.value.sending)
        assertEquals(Loadable.Failed("IOException: offline"), viewModel.uiState.value.history)
    }

    @Test
    fun `a failed send keeps the text, shows the error and loads page 1 again`() = runTest {
        coEvery { luscii.sendMessage(any()) } throws IOException("offline")
        val viewModel = loadedViewModel()
        viewModel.messageFieldState.setTextAndPlaceCursorAtEnd("Hello")

        viewModel.send()
        advanceUntilIdle()

        assertEquals("Hello", viewModel.messageFieldState.text.toString())
        assertEquals(Operation.Failed("IOException: offline"), viewModel.uiState.value.sending)
        coVerify(exactly = 2) { luscii.getMessages(1, 5) }
    }

    @Test
    fun `toggling a message selects it, and toggling it again deselects it`() = runTest {
        val viewModel = loadedViewModel()
        val first = messageId()
        val second = messageId()

        viewModel.toggleSelected(first)
        viewModel.toggleSelected(second)

        assertEquals(setOf(first, second), viewModel.uiState.value.selectedIds)

        viewModel.toggleSelected(first)

        assertEquals(setOf(second), viewModel.uiState.value.selectedIds)
    }

    @Test
    fun `marking as read with nothing selected calls nothing`() = runTest {
        val viewModel = loadedViewModel()

        viewModel.markSelectedAsRead()
        advanceUntilIdle()

        coVerify(exactly = 0) { luscii.markMessagesAsRead(any()) }
        coVerify(exactly = 1) { luscii.getTodayUnreadMessageCount() }
        coVerify(exactly = 1) { luscii.getMessages(any(), any()) }
        assertEquals(Operation.Idle, viewModel.uiState.value.markingAsRead)
    }

    @Test
    fun `marking as read marks exactly the selected messages, succeeds and reloads the count and page 1`() = runTest {
        val marked = mutableListOf<Collection<Message>>()
        coEvery { luscii.markMessagesAsRead(capture(marked)) } just Runs
        val first = message()
        val second = message()
        val third = message()
        coEvery { luscii.getMessages(1, 5) } returns page(first, second, third, hasNextPage = false)
        val viewModel = loadedViewModel()
        viewModel.toggleSelected(first.id)
        viewModel.toggleSelected(second.id)
        viewModel.toggleSelected(third.id)
        viewModel.toggleSelected(second.id)
        coEvery { luscii.getTodayUnreadMessageCount() } returns 1

        viewModel.markSelectedAsRead()
        assertEquals(Operation.Running, viewModel.uiState.value.markingAsRead)
        advanceUntilIdle()

        assertEquals(listOf(setOf(first, third)), marked.map { it.toSet() })
        assertEquals(Operation.Succeeded, viewModel.uiState.value.markingAsRead)
        assertEquals(Loadable.Loaded(1), viewModel.uiState.value.todayUnreadCount)
        coVerify(exactly = 2) { luscii.getMessages(1, 5) }
        assertEquals(emptySet<Message.Id>(), viewModel.uiState.value.selectedIds)
    }

    @Test
    fun `a failed mark as read shows the error and loads the count and page 1 again`() = runTest {
        coEvery { luscii.markMessagesAsRead(any()) } throws IOException("offline")
        val viewModel = loadedViewModel()
        viewModel.toggleSelected(newest.id)

        viewModel.markSelectedAsRead()
        advanceUntilIdle()

        assertEquals(Operation.Failed("IOException: offline"), viewModel.uiState.value.markingAsRead)
        assertEquals(emptySet<Message.Id>(), viewModel.uiState.value.selectedIds)
        coVerify(exactly = 2) { luscii.getTodayUnreadMessageCount() }
        coVerify(exactly = 2) { luscii.getMessages(1, 5) }
    }

    @Test
    fun `logging out logs out of the SDK, resets the state and then calls onLoggedOut`() = runTest {
        coEvery { luscii.logout() } just Runs
        val viewModel = loadedViewModel()
        viewModel.toggleSelected(messageId())
        var stateWhenLoggedOut: MessagesState? = null

        viewModel.logout { stateWhenLoggedOut = viewModel.uiState.value }
        advanceUntilIdle()

        coVerify(exactly = 1) { luscii.logout() }
        assertEquals(MessagesState(), stateWhenLoggedOut)
        assertEquals(MessagesState(), viewModel.uiState.value)
    }

    @Test
    fun `logging out finishes in the SDK when the screen closes during it`() = runTest {
        val sdkLogout = CompletableDeferred<Unit>()
        var finished = false
        coEvery { luscii.logout() } coAnswers { sdkLogout.await(); finished = true }
        val viewModel = loadedViewModel()

        viewModel.logout {}
        advanceUntilIdle()
        // As when Back closes the screen while the logout runs.
        viewModel.viewModelScope.cancel()
        sdkLogout.complete(Unit)
        advanceUntilIdle()

        assertTrue(finished)
    }

    @Test
    fun `logging out also resets the state and calls onLoggedOut when the SDK fails to log out`() = runTest {
        coEvery { luscii.logout() } throws IOException("offline")
        val viewModel = loadedViewModel()
        var stateWhenLoggedOut: MessagesState? = null

        viewModel.logout { stateWhenLoggedOut = viewModel.uiState.value }
        advanceUntilIdle()

        assertEquals(MessagesState(), stateWhenLoggedOut)
        assertEquals(MessagesState(), viewModel.uiState.value)
    }

    @Test
    fun `the last action flow result is stored`() = runTest {
        val viewModel = loadedViewModel()
        val completed = ActionFlowResult.Completed(mockk())
        val cancelled = ActionFlowResult.Cancelled(mockk())

        viewModel.onActionFlowResult(completed)

        assertSame(completed, viewModel.uiState.value.lastActionFlowResult)

        viewModel.onActionFlowResult(cancelled)

        assertSame(cancelled, viewModel.uiState.value.lastActionFlowResult)
    }

    private fun TestScope.loadedViewModel(): MessagesViewModel {
        val viewModel = MessagesViewModel(luscii)
        advanceUntilIdle()
        return viewModel
    }

    private val MessagesViewModel.history: MessagesState.History
        get() = when (val history = uiState.value.history) {
            is Loadable.Loaded -> history.value
            else -> throw AssertionError("The history is not loaded: $history")
        }
}

// The SDK models have internal constructors, so the tests mock them.
private fun message(): Message = mockk { every { id } returns messageId() }

private fun messageId(): Message.Id = mockk()

private fun page(vararg messages: Message, hasNextPage: Boolean): MessagePage {
    val page = mockk<MessagePage>()
    every { page.messages } returns messages.toList()
    every { page.hasNextPage } returns hasNextPage
    return page
}
