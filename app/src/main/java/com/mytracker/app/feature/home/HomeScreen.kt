package com.mytracker.app.feature.home

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mytracker.app.R
import com.mytracker.app.core.designsystem.*

@Composable
fun HomeScreen(onOpenExpenses: () -> Unit, onOpenCalendar: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(24.dp)) {
        SectionTitle("A little more clarity.", "Your everyday space")
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary), shape = MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                TrackerIcon(R.drawable.ic_expenses)
                Text("Make every peso\ncount.", style = MaterialTheme.typography.headlineLarge)
                Text("Keep your daily purchases in one place.")
                Button(onClick = onOpenExpenses, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.primary)) {
                    ActionLabel(R.drawable.ic_expenses, "Open expenses")
                }
            }
        }
        Text("Your planner", style = MaterialTheme.typography.titleLarge)
        Card(onClick = onOpenCalendar, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconTile(R.drawable.ic_calendar)
                Column(Modifier.weight(1f)) {
                    Text("Calendar", style = MaterialTheme.typography.titleMedium)
                    Text("Coming soon", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TrackerIcon(R.drawable.ic_chevron)
            }
        }
    }
}
