package com.luscii.sdk.demo.messages

import com.luscii.sdk.actions.ActionFlowResult
import com.luscii.sdk.messaging.Message
import com.luscii.sdk.messaging.MessagingAvailability

data class MessagesState(
    val availability: Loadable<MessagingAvailability> = Loadable.Loading,
    val todayUnreadCount: Loadable<Int> = Loadable.Loading,
    val history: Loadable<History> = Loadable.Loading,
    val selectedIds: Set<Message.Id> = emptySet(),
    val sending: Operation = Operation.Idle,
    val markingAsRead: Operation = Operation.Idle,
    val lastActionFlowResult: ActionFlowResult? = null,
) {
    data class History(
        val messages: List<Message>,
        val hasNextPage: Boolean,
        val isLoadingOlder: Boolean = false,
        val olderError: String? = null,
    )
}

sealed interface Loadable<out T> {
    data object Loading : Loadable<Nothing>
    data class Loaded<T>(val value: T) : Loadable<T>
    data class Failed(val error: String) : Loadable<Nothing>
}

inline fun <T, R> Loadable<T>.map(transform: (T) -> R): Loadable<R> = when (this) {
    Loadable.Loading -> Loadable.Loading
    is Loadable.Loaded -> Loadable.Loaded(transform(value))
    is Loadable.Failed -> this
}

sealed interface Operation {
    data object Idle : Operation
    data object Running : Operation
    data object Succeeded : Operation
    data class Failed(val error: String) : Operation
}
