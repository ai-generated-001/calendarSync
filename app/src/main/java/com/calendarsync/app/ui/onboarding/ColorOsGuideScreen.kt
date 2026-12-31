package com.calendarsync.app.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.calendarsync.app.sync.coloros.ColorOsHelper

@Composable
fun ColorOsGuideScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isExempt by remember { mutableStateOf(ColorOsHelper.isIgnoringBatteryOptimizations(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isExempt = ColorOsHelper.isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("ColorOS 17 Background Guide", style = MaterialTheme.typography.headlineSmall)

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Battery Optimization Status", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (isExempt) "Exempt — background sync can run reliably."
                    else "Not exempt — ColorOS may kill or delay background sync.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isExempt) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
        }

        Text("1. Disable battery optimization for CalendarSync.")
        Text("2. In App Info → Battery usage, enable Allow background activity and Allow auto-launch.")
        Text("3. Keep CalendarSync excluded from ColorOS App Freeze / Sleep standby optimization.")

        Button(
            onClick = {
                runCatching {
                    context.startActivity(ColorOsHelper.requestIgnoreBatteryOptimizationsIntent(context))
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Request Battery Exemption")
        }
        OutlinedButton(
            onClick = {
                runCatching {
                    context.startActivity(ColorOsHelper.appDetailsSettingsIntent(context))
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Open App Info Settings")
        }
    }
}
