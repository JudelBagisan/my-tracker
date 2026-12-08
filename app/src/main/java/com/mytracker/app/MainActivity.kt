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
import com.mytracker.app.feature.auth.AuthViewModel
import com.mytracker.app.feature.auth.AuthenticatedApp
import com.mytracker.app.feature.auth.EncryptedAuthStore
import com.mytracker.app.feature.auth.SupabaseAuthRepository
import com.mytracker.app.feature.expenses.LocalExpenseDataSource
import com.mytracker.app.feature.expenses.PersonalCollectionSource
import com.mytracker.app.feature.expenses.DeferredExpenseDataSource

class MainActivity : ComponentActivity() {
    private val authModel by viewModels<AuthViewModel> {
        viewModelFactory {
            initializer {
                AuthViewModel(localFactory = { scope -> AccountStorage(applicationContext, scope) },
                    expenseSourceFactory = { account, local, auth ->
                        DeferredExpenseDataSource {
                            LocalExpenseDataSource(account, (local as AccountStorage).repository(account), auth as PersonalCollectionSource)
                        }
                    }) { scope ->
                    SupabaseAuthRepository(EncryptedAuthStore(applicationContext), scope)
                }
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
            MyTrackerTheme { AuthenticatedApp(authModel) }
        }
        if (savedInstanceState == null) consumeLink(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        consumeLink(intent)
    }

    private fun consumeLink(incoming: Intent) {
        val link = incoming.dataString ?: return
        incoming.data = null
        intent = Intent(this, MainActivity::class.java)
        authModel.acceptLink(link)
    }
}
