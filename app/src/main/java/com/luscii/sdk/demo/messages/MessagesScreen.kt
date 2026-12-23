package com.luscii.sdk.demo.messages

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.luscii.sdk.actions.Action
import com.luscii.sdk.actions.LaunchActionFlowActivityResultContract
import com.luscii.sdk.messaging.Message
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

@Composable
fun MessagesScreen(
    actionFlowActivityResultContract: LaunchActionFlowActivityResultContract,
    onLoggedOut: () -> Unit,
    viewModel: MessagesViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()

    val actionFlowLauncher = rememberLauncherForActivityResult(actionFlowActivityResultContract) {
        viewModel.onActionFlowResult(it)
    }

    MessagesScreenContent(
        state,
        viewModel.messageFieldState,
        logout = { viewModel.logout(onLoggedOut) },
        refreshAvailability = viewModel::refreshAvailability,
        refreshTodayUnreadCount = viewModel::refreshTodayUnreadCount,
        send = viewModel::send,
        markSelectedAsRead = viewModel::markSelectedAsRead,
        refreshHistory = viewModel::refreshHistory,
        loadOlder = viewModel::loadOlder,
        toggleSelected = viewModel::toggleSelected,
        launchActionFlow = { actionFlowLauncher.launch(it) },
    )
}

@Composable
private fun MessagesScreenContent(
    state: MessagesState,
    messageFieldState: TextFieldState,
    logout: () -> Unit,
    refreshAvailability: () -> Unit,
    refreshTodayUnreadCount: () -> Unit,
    send: () -> Unit,
    markSelectedAsRead: () -> Unit,
    refreshHistory: () -> Unit,
    loadOlder: () -> Unit,
    toggleSelected: (Message.Id) -> Unit,
    launchActionFlow: (Action) -> Unit,
) {
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            Modifier
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Button(onClick = logout) {
                Text("Log out")
            }

            if (state.lastActionFlowResult != null) {
                Text("Last action flow result: ${state.lastActionFlowResult}")
            }

            Section("Messaging availability", refresh = refreshAvailability) {
                Text(
                    when (val availability = state.availability) {
                        Loadable.Loading -> "Loading"
                        is Loadable.Failed -> "Could not load the availability: ${availability.error}"
                        is Loadable.Loaded -> "Enabled: ${availability.value.isEnabled}, " +
                                "can reply: ${availability.value.canReply}"
                    }
                )
            }

            Section("Today's unread messages", refresh = refreshTodayUnreadCount) {
                Text(
                    when (val count = state.todayUnreadCount) {
                        Loadable.Loading -> "Loading"
                        // A failure is shown as a failure, never as 0.
                        is Loadable.Failed -> "Could not load today's unread count: ${count.error}"
                        is Loadable.Loaded -> "${count.value} unread, received today"
                    }
                )
            }

            Section("Send a message") {
                SendForm(state, messageFieldState, send)
            }

            Section("Mark as read") {
                Button(
                    onClick = markSelectedAsRead,
                    enabled = state.selectedIds.isNotEmpty() &&
                            state.markingAsRead != Operation.Running,
                ) {
                    Text("Mark ${state.selectedIds.size} selected messages as read")
                }

                OperationResult(state.markingAsRead, done = "Marked as read")
            }

            Section("Messages", refresh = refreshHistory) {
                History(state, loadOlder, toggleSelected, launchActionFlow)
            }
        }
    }
}

@Composable
private fun Section(
    title: String,
    refresh: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)

            if (refresh != null) {
                OutlinedButton(onClick = refresh) {
                    Text("Refresh")
                }
            }
        }

        content()
    }
}

@Composable
private fun SendForm(
    state: MessagesState,
    messageFieldState: TextFieldState,
    send: () -> Unit,
) {
    // Sending follows the loaded availability. The SDK checks it again on every send.
    val canReply = (state.availability as? Loadable.Loaded)?.value?.canReply == true

    TextField(
        messageFieldState,
        modifier = Modifier.fillMaxWidth(),
        // Not editable while sending: a sent message clears the field, and would clear text
        // typed in the meantime too.
        enabled = canReply && state.sending != Operation.Running,
        label = { Text("Message") },
    )

    Button(
        onClick = send,
        enabled = canReply && messageFieldState.text.isNotBlank() &&
                state.sending != Operation.Running,
    ) {
        Text("Send")
    }

    if (state.availability is Loadable.Loaded && !canReply) {
        Text("The patient cannot reply to messages.")
    }

    OperationResult(state.sending, done = "Sent")
}

@Composable
private fun OperationResult(operation: Operation, done: String) {
    when (operation) {
        Operation.Idle -> Unit
        Operation.Running -> CircularProgressIndicator()
        Operation.Succeeded -> Text(done)
        is Operation.Failed -> Text("Failed: ${operation.error}", color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun History(
    state: MessagesState,
    loadOlder: () -> Unit,
    toggleSelected: (Message.Id) -> Unit,
    launchActionFlow: (Action) -> Unit,
) {
    when (val history = state.history) {
        Loadable.Loading -> CircularProgressIndicator()

        is Loadable.Failed -> Text("Could not load the messages: ${history.error}")

        is Loadable.Loaded -> {
            if (history.value.messages.isEmpty()) {
                Text("No messages")
            }

            history.value.messages.forEach { message ->
                MessageItem(
                    message,
                    isSelected = message.id in state.selectedIds,
                    toggleSelected = { toggleSelected(message.id) },
                    launchActionFlow = launchActionFlow,
                )
            }

            if (history.value.olderError != null) {
                Text("Could not load older messages: ${history.value.olderError}")
            }

            if (history.value.isLoadingOlder) {
                CircularProgressIndicator()
            } else if (history.value.hasNextPage) {
                Button(onClick = loadOlder) {
                    Text("Load older messages")
                }
            }
        }
    }
}

@Composable
private fun MessageItem(
    message: Message,
    isSelected: Boolean,
    toggleSelected: () -> Unit,
    launchActionFlow: (Action) -> Unit,
) {
    val sender = message.sender

    // Only messages from the care team that are not read yet are offered for marking as read.
    val canMarkAsRead = !message.isFromPatient && message.readAt == null

    ListItem(
        overlineContent = {
            Text(
                when {
                    message.isFromPatient -> "You"
                    sender != null -> "${sender.firstName} ${sender.lastName}"
                    else -> "No sender"
                }
            )
        },
        headlineContent = { Text(message.content) },
        supportingContent = {
            Column {
                Text("Sent at: ${message.sentAt.display()}")

                Text("Read at: ${message.readAt?.display() ?: "not read"}")

                message.actions.forEach { EmbeddedAction(it, launchActionFlow) }
            }
        },
        trailingContent = if (canMarkAsRead) {
            { Checkbox(checked = isSelected, onCheckedChange = { toggleSelected() }) }
        } else {
            null
        },
    )
}

@Composable
private fun EmbeddedAction(action: Action, launchActionFlow: (Action) -> Unit) {
    // Only a launchable action can be tapped. Launching any other action starts no flow and
    // returns ActionFlowResult.Error.
    val isLaunchable = action.isLaunchable()

    Text(
        "Action: ${action.name}, category: ${action.category}, " +
                "completed at: ${action.completedAt?.display() ?: "not completed"}, " +
                "status: ${action.getLaunchableStatus()}",
        Modifier
            .clickable(enabled = isLaunchable) { launchActionFlow(action) }
            .padding(vertical = 8.dp),
        color = if (isLaunchable) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
    )
}

private fun ZonedDateTime.display(): String =
    withZoneSameInstant(ZoneId.systemDefault()).format(DateTimeFormatter.RFC_1123_DATE_TIME)
