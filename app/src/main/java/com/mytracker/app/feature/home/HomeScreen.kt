package com.mytracker.app.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.mytracker.app.R
import com.mytracker.app.core.designsystem.TrackerButton
import com.mytracker.app.core.designsystem.TrackerCard
import com.mytracker.app.core.designsystem.TrackerHeading
import com.mytracker.app.core.designsystem.TrackerSpacing

@Composable
fun HomeScreen(
    onOpenExpenses: () -> Unit,
    onOpenCalendar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(TrackerSpacing.large)) {
        TrackerHeading(stringResource(R.string.home_title))
        Text(stringResource(R.string.home_description), style = MaterialTheme.typography.bodyLarge)
        TrackerCard(highlighted = true) {
            Text(stringResource(R.string.home_spending_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.home_spending_description), style = MaterialTheme.typography.bodyLarge)
            TrackerButton(
                text = stringResource(R.string.open_expenses),
                onClick = onOpenExpenses,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        TrackerCard {
            Text(stringResource(R.string.home_calendar_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.home_calendar_description), style = MaterialTheme.typography.bodyLarge)
            TrackerButton(
                text = stringResource(R.string.open_calendar),
                onClick = onOpenCalendar,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
