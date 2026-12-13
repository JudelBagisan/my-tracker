package com.mytracker.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mytracker.app.core.designsystem.TrackerSpacing
import com.mytracker.app.feature.home.HomeRoute
import com.mytracker.app.feature.calendar.CalendarController
import com.mytracker.app.feature.calendar.CalendarScreen
import com.mytracker.app.feature.calendar.CalendarRequests
import com.mytracker.app.feature.calendar.UpcomingActivities
import com.mytracker.app.feature.insights.InsightsScreen
import com.mytracker.app.feature.shared.SharedController
import com.mytracker.app.feature.shared.SharedScreen
import com.mytracker.app.feature.shell.SettingsScreen
import com.mytracker.app.feature.expenses.ExpenseController
import com.mytracker.app.feature.expenses.ExpenseScreen
import com.mytracker.app.core.sync.UploadState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyTrackerApp(
    accountId: String,
    accountEmail: String, authMessage: String?, accountBusy: Boolean, signingOut: Boolean, onSignOut: () -> Unit,
    startDestination: String, pendingCount: Int, onStartDestinationChange: (String) -> Unit,
    expenses: ExpenseController,
    calendar: CalendarController,
    upload: UploadState, retryUpload: () -> Unit,
    shared: SharedController? = null,
    settings: com.mytracker.app.feature.shell.SettingsActions? = null,
) {
    var destinationName by rememberSaveable { mutableStateOf(startDestination) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var sectionPickerOpen by rememberSaveable { mutableStateOf(false) }
    fun openCalendar() {
        settingsOpen = false
        sectionPickerOpen = false
        destinationName = AppDestination.Calendar.name
    }
    CalendarRequests(accountId, calendar, ::openCalendar)
    val destination = AppDestination.entries.firstOrNull { it.name == destinationName }
        ?: AppDestination.Home
    val savedScreens = rememberSaveableStateHolder()
    val density = LocalDensity.current
    val windowWidth = with(density) { LocalWindowInfo.current.containerSize.width.toDp() }
    val useSectionPicker = density.fontScale >= 1.3f || windowWidth < 360.dp

    BackHandler(enabled = !sectionPickerOpen && (settingsOpen || destination != AppDestination.Home)) {
        if (settingsOpen) settingsOpen = false else destinationName = AppDestination.Home.name
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(if (settingsOpen) R.string.settings_title else R.string.app_name), style = MaterialTheme.typography.titleLarge)
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.primary,
                ),
                navigationIcon = {
                    if (settingsOpen) {
                        IconButton(onClick = { settingsOpen = false }) {
                            Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
                        }
                    }
                    else Icon(painterResource(R.drawable.ic_expenses), null, Modifier.padding(start = 20.dp, end = 8.dp).size(24.dp))
                },
                actions = {
                    if (!settingsOpen) {
                        IconButton(onClick = { settingsOpen = true }) {
                            Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.open_settings))
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (!settingsOpen) {
                if (useSectionPicker) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        OutlinedButton(
                            onClick = { sectionPickerOpen = true },
                            modifier = Modifier
                                .navigationBarsPadding()
                                .padding(horizontal = TrackerSpacing.large, vertical = TrackerSpacing.small)
                                .fillMaxWidth()
                                .heightIn(min = 56.dp),
                        ) {
                            Text(stringResource(R.string.change_section, stringResource(destination.label)))
                        }
                    }
                } else {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        AppDestination.entries.forEach { item ->
                            NavigationBarItem(
                                selected = item == destination,
                                onClick = { destinationName = item.name },
                                icon = { Icon(painterResource(item.icon), contentDescription = null) },
                                label = { Text(stringResource(item.label)) },
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            val screenKey = if (settingsOpen) "settings" else destination.name
            savedScreens.SaveableStateProvider(screenKey) {
                val contentModifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(TrackerSpacing.large)
                when {
                    settingsOpen -> SettingsScreen(accountEmail, authMessage, accountBusy, signingOut, onSignOut,
                        startDestination, pendingCount, onStartDestinationChange, contentModifier, upload, retryUpload, settings)
                    destination == AppDestination.Home -> HomeRoute(
                        accountId, expenses, upload, pendingCount, retryUpload,
                        onOpenExpenses = { destinationName = AppDestination.Expenses.name },
                        upcoming = { UpcomingActivities(accountId, calendar, ::openCalendar) },
                        modifier = contentModifier,
                    )
                    destination == AppDestination.Expenses -> ExpenseScreen(expenses,
                        Modifier.widthIn(max = 720.dp).fillMaxSize(), pendingCount, upload, retryUpload)
                    destination == AppDestination.Calendar -> CalendarScreen(calendar, Modifier.widthIn(max = 720.dp).fillMaxSize(),
                        upload.activityPhase, retryUpload)
                    destination == AppDestination.Insights -> InsightsScreen(accountId, expenses, upload, pendingCount,
                        retryUpload, Modifier.widthIn(max = 720.dp).fillMaxSize())
                    else -> if (shared != null) SharedScreen(accountId, shared,
                        Modifier.widthIn(max = 720.dp).fillMaxSize(), upload.sharedPhase) else Text("Sign in to share")
                }
            }
        }
    }

    if (sectionPickerOpen) {
        AlertDialog(
            onDismissRequest = { sectionPickerOpen = false },
            title = { Text(stringResource(R.string.choose_section)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(TrackerSpacing.small),
                ) {
                    AppDestination.entries.forEach { item ->
                        TextButton(
                            onClick = {
                                destinationName = item.name
                                sectionPickerOpen = false
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .semantics { selected = item == destination },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(TrackerSpacing.medium),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(painterResource(item.icon), null, Modifier.size(24.dp))
                                Text(stringResource(item.label), modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { sectionPickerOpen = false }) { Text(stringResource(R.string.close)) }
            },
        )
    }
}
