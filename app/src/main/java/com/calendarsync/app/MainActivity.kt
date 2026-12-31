package com.calendarsync.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.calendarsync.app.data.remote.auth.GoogleAuthManager
import com.calendarsync.app.domain.repository.AuthRepository
import com.calendarsync.app.sync.worker.SyncScheduler
import com.calendarsync.app.ui.navigation.CalendarSyncNavHost
import com.calendarsync.app.ui.theme.CalendarSyncTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var authRepository: AuthRepository

    @Inject
    lateinit var syncScheduler: SyncScheduler

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleAuthCallbackIfNeeded(intent)
        setContent {
            CalendarSyncTheme {
                CalendarSyncNavHost()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAuthCallbackIfNeeded(intent)
    }

    override fun onResume() {
        super.onResume()
        if (!GoogleAuthManager.isAuthCallbackIntent(intent)) {
            authRepository.resetInProgressIfIdle()
        }
    }

    private fun handleAuthCallbackIfNeeded(intent: Intent?) {
        if (intent == null || !GoogleAuthManager.isAuthCallbackIntent(intent)) return
        lifecycleScope.launch {
            authRepository.handleAuthorizationResponse(intent).onSuccess {
                syncScheduler.scheduleLocalChangeTrigger()
            }
        }
    }
}
