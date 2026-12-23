package com.luscii.sdk.demo.messages

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.luscii.sdk.Luscii
import com.luscii.sdk.actions.ActionFlowResult
import com.luscii.sdk.messaging.Message
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

// Small, so "Load older messages" also shows for a patient with few messages.
private const val PAGE_SIZE = 5

@HiltViewModel
class MessagesViewModel @Inject constructor(
    private val luscii: Luscii
) : ViewModel() {
    private val _uiState: MutableStateFlow<MessagesState> = MutableStateFlow(MessagesState())
    val uiState: StateFlow<MessagesState> = _uiState

    val messageFieldState = TextFieldState()

    private var nextPage = 2

    // A new load cancels the one still running, so a slower, older answer never overwrites it.
    private var availabilityJob: Job? = null
    private var todayUnreadCountJob: Job? = null
    private var historyJob: Job? = null

    // Opening the screen loads everything, but marks nothing as read.
    init {
        refreshAvailability()
        refreshTodayUnreadCount()
        refreshHistory()
    }

    fun refreshAvailability() {
        availabilityJob?.cancel()
        _uiState.update { it.copy(availability = Loadable.Loading) }

        availabilityJob = viewModelScope.launch {
            val availability = attempt { luscii.getMessagingAvailability() }.toLoadable()
            _uiState.update { it.copy(availability = availability) }
        }
    }

    fun refreshTodayUnreadCount() {
        todayUnreadCountJob?.cancel()
        _uiState.update { it.copy(todayUnreadCount = Loadable.Loading) }

        todayUnreadCountJob = viewModelScope.launch {
            val count = attempt { luscii.getTodayUnreadMessageCount() }.toLoadable()
            _uiState.update { it.copy(todayUnreadCount = count) }
        }
    }

    /** Loads the newest page again, in place of the messages loaded before. */
    fun refreshHistory() {
        historyJob?.cancel()
        _uiState.update { it.copy(history = Loadable.Loading, selectedIds = emptySet()) }

        historyJob = viewModelScope.launch {
            val page = attempt { luscii.getMessages(page = 1, pageSize = PAGE_SIZE) }.toLoadable()
            nextPage = 2
            _uiState.update { state ->
                state.copy(history = page.map { MessagesState.History(it.messages, it.hasNextPage) })
            }
        }
    }

    fun loadOlder() {
        val history = (_uiState.value.history as? Loadable.Loaded)?.value ?: return
        if (!history.hasNextPage || historyJob?.isActive == true) return

        updateHistory { it.copy(isLoadingOlder = true, olderError = null) }

        historyJob = viewModelScope.launch {
            attempt { luscii.getMessages(page = nextPage, pageSize = PAGE_SIZE) }
                .onSuccess { page ->
                    nextPage++
                    updateHistory { history ->
                        // A message that arrives after a page was loaded moves every message one
                        // place down, so this page can start with a message that is shown already.
                        val shownIds = history.messages.mapTo(HashSet()) { it.id }
                        history.copy(
                            messages = history.messages + page.messages.filterNot { it.id in shownIds },
                            hasNextPage = page.hasNextPage,
                            isLoadingOlder = false,
                        )
                    }
                }
                .onFailure { e ->
                    updateHistory { it.copy(isLoadingOlder = false, olderError = e.describe()) }
                }
        }
    }

    fun send() {
        val content = messageFieldState.text.toString()
        _uiState.update { it.copy(sending = Operation.Running) }

        viewModelScope.launch {
            val sent = attempt { luscii.sendMessage(content) }
                .onSuccess { messageFieldState.clearText() }
            _uiState.update { it.copy(sending = sent.toOperation()) }
            // Reloaded after a failed send too. It may still have reached the backend, and the
            // history shows whether it did, before the message is sent again. If this reload
            // fails, the history shows that error and the send keeps its own outcome.
            refreshHistory()
        }
    }

    fun toggleSelected(id: Message.Id) {
        _uiState.update {
            it.copy(selectedIds = if (id in it.selectedIds) it.selectedIds - id else it.selectedIds + id)
        }
    }

    fun markSelectedAsRead() {
        val state = _uiState.value
        val history = (state.history as? Loadable.Loaded)?.value ?: return
        val selected = history.messages.filter { it.id in state.selectedIds }
        if (selected.isEmpty()) return

        _uiState.update { it.copy(markingAsRead = Operation.Running) }

        viewModelScope.launch {
            // The SDK leaves out the patient's own messages and the ones that are already read.
            val marked = attempt { luscii.markMessagesAsRead(selected) }
            _uiState.update { it.copy(markingAsRead = marked.toOperation()) }
            // Reloaded after a failed mark too. It may still have marked the messages, and the
            // reload shows whether it did, so they are not marked again and given a new read time.
            refreshTodayUnreadCount()
            refreshHistory()
        }
    }

    fun logout(onLoggedOut: () -> Unit) {
        viewModelScope.launch {
            // The SDK has no session afterwards, also when logging out fails. Not cancelled when
            // the screen closes during the logout, for example with Back, so the SDK's logout
            // never stops halfway.
            withContext(NonCancellable) { attempt { luscii.logout() } }
            _uiState.value = MessagesState()
            onLoggedOut()
        }
    }

    fun onActionFlowResult(result: ActionFlowResult) {
        _uiState.update { it.copy(lastActionFlowResult = result) }
    }

    private fun updateHistory(change: (MessagesState.History) -> MessagesState.History) {
        _uiState.update { it.copy(history = it.history.map(change)) }
    }
}

// Like runCatching, but a cancelled call stays cancelled.
private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

private fun <T> Result<T>.toLoadable(): Loadable<T> =
    fold(onSuccess = { Loadable.Loaded(it) }, onFailure = { Loadable.Failed(it.describe()) })

private fun Result<*>.toOperation(): Operation =
    fold(onSuccess = { Operation.Succeeded }, onFailure = { Operation.Failed(it.describe()) })

private fun Throwable.describe() = "${this::class.simpleName}: $message"
