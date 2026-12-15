package de.nyxnord.kraftlog

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import de.nyxnord.kraftlog.ui.navigation.KraftLogNavHost
import de.nyxnord.kraftlog.ui.navigation.TopLevelDestination
import de.nyxnord.kraftlog.ui.navigation.navigateToTopLevel
import de.nyxnord.kraftlog.ui.theme.KraftLogTheme
import de.nyxnord.kraftlog.ui.weight.WeightScreen
import de.nyxnord.kraftlog.widget.EXTRA_START_ROUTINE_ID
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {

    private val pendingRoutineId = MutableStateFlow(Long.MIN_VALUE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as KraftLogApplication
        // Only a fresh launch carries a new widget tap. On recreation (rotation, process
        // restore) or a relaunch from recents the intent is the old one, and acting on it
        // again pushed a second workout screen onto the back stack.
        val fromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !fromHistory) extractWidgetIntent(intent)
        setContent {
            val routineId by pendingRoutineId.collectAsState()
            KraftLogTheme {
                KraftLogApp(app = app, widgetRoutineId = routineId) {
                    pendingRoutineId.value = Long.MIN_VALUE
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractWidgetIntent(intent)
    }

    private fun extractWidgetIntent(intent: Intent) {
        val routineId = intent.getLongExtra(EXTRA_START_ROUTINE_ID, Long.MIN_VALUE)
        if (routineId != Long.MIN_VALUE) {
            pendingRoutineId.value = routineId
            // Consumed: a later recreation of this activity instance must not replay it.
            intent.removeExtra(EXTRA_START_ROUTINE_ID)
        }
    }
}

@Composable
fun KraftLogApp(
    app: KraftLogApplication,
    widgetRoutineId: Long = Long.MIN_VALUE,
    onWidgetNavigated: () -> Unit = {}
) {
    val weightOnlyMode by app.appPreferences.weightOnlyMode.collectAsState()

    if (weightOnlyMode) {
        // Weight-only mode: no workout features, no navigation bar.
        LaunchedEffect(widgetRoutineId) {
            // A widget tap would start a workout, which this mode hides; drop it.
            if (widgetRoutineId != Long.MIN_VALUE) onWidgetNavigated()
        }
        WeightScreen(app = app)
        return
    }

    val navController = rememberNavController()
    val currentEntry by navController.currentBackStackEntryAsState()

    val currentDestination = TopLevelDestination.entries.firstOrNull { dest ->
        currentEntry?.destination?.route?.startsWith(dest.route) == true
    } ?: TopLevelDestination.HOME

    LaunchedEffect(widgetRoutineId) {
        if (widgetRoutineId != Long.MIN_VALUE) {
            navController.navigate("active_workout/$widgetRoutineId")
            onWidgetNavigated()
        }
    }

    NavigationSuiteScaffold(
        navigationSuiteItems = {
            TopLevelDestination.entries.forEach { dest ->
                item(
                    icon = { Icon(dest.icon, contentDescription = dest.label) },
                    label = { Text(dest.label) },
                    selected = dest == currentDestination,
                    onClick = { navController.navigateToTopLevel(dest) }
                )
            }
        }
    ) {
        KraftLogNavHost(navController = navController, app = app)
    }
}
