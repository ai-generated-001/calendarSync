package com.calendarsync.app.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.calendarsync.app.sync.coloros.ColorOsHelper

@Composable
fun ColorOsGuideScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("ColorOS 17 Background Guide", style = MaterialTheme.typography.headlineSmall)
        Text("1. Disable battery optimization for CalendarSync.")
        Text("2. Allow auto-launch and background activity in App Info.")
        Text("3. Keep CalendarSync excluded from ColorOS background app freeze.")
        Button(
            onClick = {
                runCatching {
                    context.startActivity(ColorOsHelper.requestIgnoreBatteryOptimizationsIntent(context))
                }
            },
        ) {
            Text("Request Battery Exemption")
        }
        Button(
            onClick = {
                runCatching {
                    context.startActivity(ColorOsHelper.appDetailsSettingsIntent(context))
                }
            },
        ) {
            Text("Open App Info Settings")
        }
    }
}
