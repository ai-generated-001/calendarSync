package com.calendarsync.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.calendarsync.app.ui.navigation.CalendarSyncNavHost
import com.calendarsync.app.ui.theme.CalendarSyncTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CalendarSyncTheme {
                CalendarSyncNavHost()
            }
        }
    }
}
