package app.podsbattery

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Notifications.createChannels(this)
        BatteryService.start(this)
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) { Screen() }
            }
        }
    }
}

@SuppressLint("BatteryLife") // sideloaded personal app; asking for unrestricted battery use is the point
@Composable
private fun Screen() {
    val context = LocalContext.current
    val state by PodsRepository.state.collectAsState()

    // Re-check permissions whenever the screen comes back (e.g. returning from Settings).
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        refresh++
        BatteryService.start(context)
        onPauseOrDispose {}
    }
    // Tick so "updated 12 s ago" stays current.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { now = System.currentTimeMillis(); delay(1_000) }
    }

    val btOk = remember(refresh) { Permissions.bluetoothGranted(context) }
    val notifOk = remember(refresh) { Permissions.notificationsGranted(context) }
    val batteryOk = remember(refresh) { Permissions.batteryUnrestricted(context) }
    val askPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refresh++
        BatteryService.start(context)
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val battery = state.battery
        Text(state.name ?: "AirPods", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        Text(
            when {
                !btOk -> "Needs Bluetooth permission to talk to your AirPods"
                !state.bluetoothOn -> "Bluetooth is off"
                !state.connected ->
                    if (battery != null) "Not connected · last known levels" else "Connect your AirPods to see their battery"
                state.link == Link.FAILED -> "Couldn't read the battery: ${state.error ?: "connection refused"}"
                battery == null -> "Connecting…"
                else -> "Connected · updated ${formatAgo((now - state.batteryAt) / 1000)}"
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Level("Left", battery?.left, Modifier.weight(1f))
            Level("Right", battery?.right, Modifier.weight(1f))
            Level("Case", battery?.case, Modifier.weight(1f))
        }
        if (battery != null && battery.case == null) {
            Text(
                "The case level shows while at least one bud is in the case.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Only AirPods with noise control report a listening mode.
        val mode = state.noiseMode
        if (mode != null && state.link == Link.OPEN) {
            Text("Listening mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (m in listOf(Aap.NoiseMode.OFF, Aap.NoiseMode.NOISE_CANCELLATION, Aap.NoiseMode.TRANSPARENCY)) {
                    FilterChip(
                        selected = mode == m,
                        onClick = { PodsRepository.client?.send(Aap.setNoiseMode(m)) },
                        label = { Text(if (m == Aap.NoiseMode.NOISE_CANCELLATION) "Noise cancel" else m.label) },
                    )
                }
            }
        }

        if (!btOk || !notifOk || !batteryOk) {
            Text("Setup", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (!btOk || !notifOk) {
                SetupStep("Allow Nearby devices and notifications, so the app can talk to your AirPods and show their levels.") {
                    Button(onClick = { askPermissions.launch(Permissions.runtime) }) { Text("Allow") }
                }
            }
            if (!batteryOk) {
                SetupStep("Let the app run in the background, or Samsung may put it to sleep and the levels stop updating.") {
                    Button(onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
                        )
                    }) { Text("Allow background use") }
                }
            }
        }

        OutlinedButton(
            enabled = battery != null && notifOk,
            onClick = { Notifications.showCaseOpened(context, state) },
        ) { Text("Preview the pop-down alert") }

        Spacer(Modifier.height(8.dp))
        Text("Details", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            buildString {
                append("Link: ${state.link}${state.error?.let { " ($it)" } ?: ""}\n")
                append("Last battery packet: ${state.lastPacketHex ?: "–"}")
            },
            fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Level(label: String, pod: Aap.Pod?, modifier: Modifier = Modifier) {
    Card(modifier) {
        Column(Modifier.padding(14.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(
                pod?.let { "${it.level}%" } ?: "–",
                fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 6.dp),
            )
            LinearProgressIndicator(progress = { (pod?.level ?: 0) / 100f }, modifier = Modifier.fillMaxWidth())
            Text(
                if (pod?.charging == true) "⚡ Charging" else " ",
                style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun SetupStep(text: String, action: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(text)
            action()
        }
    }
}

private fun formatAgo(secs: Long): String = when {
    secs < 5 -> "just now"
    secs < 60 -> "$secs s"
    secs < 3600 -> "${secs / 60} min"
    else -> "${secs / 3600} h"
}.let { if (it == "just now") it else "$it ago" }
