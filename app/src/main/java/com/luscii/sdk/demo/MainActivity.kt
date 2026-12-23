package com.luscii.sdk.demo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.luscii.sdk.Luscii
import com.luscii.sdk.actions.Action
import com.luscii.sdk.actions.ActionFlowResult
import com.luscii.sdk.demo.actions.ActionsScreen
import com.luscii.sdk.demo.actions.measurement.MeasurementScreen
import com.luscii.sdk.demo.login.LoginScreen
import com.luscii.sdk.demo.messages.MessagesScreen
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.serialization.Serializable
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var luscii: Luscii

    private val navigation: NavigationViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        setContent {
            val backStack = navigation.backStack

            NavDisplay(
                backStack = backStack,
                entryDecorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator()
                ),
                entryProvider = entryProvider {
                    entry<Login> {
                        LoginScreen(
                            goToActions = { luscii.startActionsActivity(this@MainActivity) },
                            goToSchedule = { luscii.startScheduleActivity(this@MainActivity) },
                            goToSelfCare = { luscii.startSelfCareActivity(this@MainActivity) },
                            goToResults = { luscii.startResultsActivity(this@MainActivity) },
                            goToCustomActions = { backStack.add(CustomActions()) },
                            goToMessages = { backStack.add(Messages) },
                        )
                    }

                    entry<CustomActions> {
                        ActionsScreen(
                            luscii.createActionFlowActivityResultContract(),
                            startMeasurement = { backStack.add(CustomActions.Measurement(it)) }
                        )
                    }

                    entry<CustomActions.Measurement> {
                        MeasurementScreen(it.actionId)
                    }

                    entry<Messages> {
                        MessagesScreen(
                            luscii.createActionFlowActivityResultContract(),
                            // Removes only this screen. A second logout, or Back during the
                            // logout, must not remove Login as well.
                            onLoggedOut = { backStack.remove(Messages) },
                        )
                    }
                }
            )
        }
    }
}

/**
 * Holds the back stack, so a rotation keeps the open screen. With a plain `remember` a rotation
 * reset it to Login, and opening the screen again reused the view model it left behind.
 *
 * It is not saved, so after process death the demo starts at Login again. The SDK keeps its
 * login in memory only, so a restored screen could not load anything.
 */
class NavigationViewModel : ViewModel() {
    val backStack = mutableStateListOf<NavKey>(Login)
}

@Serializable
data object Login : NavKey

@Serializable
data object Messages : NavKey

@Serializable
data class CustomActions(val result: ActionFlowResult? = null) : NavKey {
    @Serializable
    data class Measurement(val actionId: Action.Id) : NavKey
}

