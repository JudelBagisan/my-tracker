package com.mytracker.app

import android.graphics.Color
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.mytracker.app.core.designsystem.MyTrackerTheme
import com.mytracker.app.core.database.AccountStorage
import com.mytracker.app.core.notifications.reminderTarget
import com.mytracker.app.core.notifications.recoverReminders
import com.mytracker.app.feature.auth.AuthViewModel
import com.mytracker.app.feature.auth.AuthenticatedApp
import com.mytracker.app.core.sync.UploadRuntime
import androidx.work.ExistingWorkPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytracker.app.feature.expenses.LocalExpenseDataSource
import com.mytracker.app.feature.expenses.PersonalCollectionSource
import com.mytracker.app.feature.calendar.LocalCalendarSource
import com.mytracker.app.feature.expenses.DeferredExpenseDataSource

class MainActivity : ComponentActivity() {
    private val uploads by lazy { UploadRuntime.get(applicationContext) }
    private val authModel by viewModels<AuthViewModel> {
        viewModelFactory {
            initializer {
                AuthViewModel(localFactory = { uploads.storage }, processOwned = true,
                    syncShared = { uploads.enqueue(it) },
                    onAccountReady = { uploads.enqueue(it, ExistingWorkPolicy.KEEP) },
                    calendarSourceFactory = { account, local, auth ->
                        LocalCalendarSource(account, auth as PersonalCollectionSource, { uploads.enqueue(account) }) {
                            (local as AccountStorage).repository(account)
                        }
                    },
                    expenseSourceFactory = { account, local, auth ->
                        DeferredExpenseDataSource {
                            LocalExpenseDataSource(account, (local as AccountStorage).repository(account), auth as PersonalCollectionSource) {
                                uploads.enqueue(account)
                            }
                        }
                    }) { uploads.auth }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.rgb(23, 37, 27)),
        )
        setContent {
            val ui = authModel.state.collectAsStateWithLifecycle().value
            val prefs = ui.localData.takeIf { it.ready && it.accountId == ui.session.userId }
            val dark = when (prefs?.appearance) {
                com.mytracker.app.core.database.Appearance.Light -> false
                com.mytracker.app.core.database.Appearance.Dark -> true
                else -> androidx.compose.foundation.isSystemInDarkTheme()
            }
            androidx.compose.runtime.SideEffect {
                val secure = android.view.WindowManager.LayoutParams.FLAG_SECURE
                if (prefs?.privacy == true) window.addFlags(secure) else window.clearFlags(secure)
                androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            MyTrackerTheme(dark) {
                androidx.compose.runtime.CompositionLocalProvider(
                    com.mytracker.app.feature.home.LocalReportZone provides
                        (prefs?.profile?.zoneId ?: java.time.ZoneId.of("Asia/Manila"))
                ) {
                    val upload = uploads.state.collectAsStateWithLifecycle().value
                    AuthenticatedApp(authModel, upload) { account -> uploads.enqueue(account, ExistingWorkPolicy.REPLACE) }
                }
            }
        }
        if (savedInstanceState == null) consumeLink(intent)
    }

    override fun onResume() {
        super.onResume()
        // Also covers returns from notification settings, precision revocation and force-stop.
        recoverReminders(applicationContext)
    }

    override fun onStart() {
        super.onStart()
        // A warm return can reuse the same ViewModel without another account binding.
        uploads.storage.state.value.accountId?.let { account ->
            if (uploads.auth.canUpload(account)) uploads.enqueue(account, ExistingWorkPolicy.KEEP)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        consumeLink(intent)
    }

    private fun consumeLink(incoming: Intent) {
        val link = incoming.dataString ?: return
        val reminder = incoming.reminderTarget()
        incoming.data = null
        intent = Intent(this, MainActivity::class.java)
        if (reminder != null) authModel.calendar.requestOpen(reminder) else authModel.acceptLink(link)
    }
}
