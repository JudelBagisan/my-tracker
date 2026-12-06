package com.mytracker.app.feature.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.mytracker.app.AppDestination
import com.mytracker.app.BuildConfig
import com.mytracker.app.R
import com.mytracker.app.core.designsystem.ContentState
import com.mytracker.app.core.designsystem.TrackerCard
import com.mytracker.app.core.designsystem.TrackerHeading
import com.mytracker.app.core.designsystem.TrackerSpacing
import com.mytracker.app.core.designsystem.TrackerStateCard

@Composable
fun FeaturePlaceholder(destination: AppDestination, modifier: Modifier = Modifier) {
    val description = when (destination) {
        AppDestination.Expenses -> R.string.expenses_description
        AppDestination.Calendar -> R.string.calendar_description
        AppDestination.Insights -> R.string.insights_description
        AppDestination.Shared -> R.string.shared_description
        AppDestination.Home -> error("Home has its own screen")
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(TrackerSpacing.large)) {
        TrackerHeading(stringResource(destination.label))
        TrackerStateCard(
            state = ContentState.Empty,
            title = stringResource(R.string.coming_soon),
            description = stringResource(description),
        )
    }
}

@Composable
fun SettingsScreen(accountEmail: String, authMessage: String?, signingOut: Boolean, onSignOut: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(TrackerSpacing.large)) {
        TrackerHeading(stringResource(R.string.settings_heading))
        TrackerCard {
            Text("Your account", style = MaterialTheme.typography.titleLarge)
            Text(accountEmail)
            authMessage?.let { Text(it) }
            OutlinedButton(onClick = onSignOut, enabled = !signingOut) {
                Text(if (signingOut) "Signing out…" else "Sign out")
            }
        }
        TrackerCard {
            Text(stringResource(R.string.settings_preferences_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.settings_preferences_description), style = MaterialTheme.typography.bodyLarge)
        }
        TrackerCard {
            Text(stringResource(R.string.about_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.build_label, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
