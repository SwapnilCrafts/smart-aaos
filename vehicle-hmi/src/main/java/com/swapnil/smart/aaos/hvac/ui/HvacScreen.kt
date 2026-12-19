package com.swapnil.smart.aaos.hvac.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.swapnil.smart.aaos.hvac.data.HvacZone
import java.util.Locale

/** Car touch targets are larger than phone ones: gloves, vibration, glance-only use. */
private val TouchTarget = 88.dp

@Composable
fun HvacRoute(viewModel: HvacViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    HvacScreen(
        state = state,
        onTemperatureStep = viewModel::onTemperatureStep,
        onFanStep = viewModel::onFanStep,
        onAcToggle = viewModel::onAcToggle,
        onPowerToggle = viewModel::onPowerToggle,
        onMessageShown = viewModel::onMessageShown,
    )
}

@Composable
fun HvacScreen(
    state: HvacUiState,
    onTemperatureStep: (HvacZone, Int) -> Unit,
    onFanStep: (Int) -> Unit,
    onAcToggle: () -> Unit,
    onPowerToggle: () -> Unit,
    onMessageShown: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            onMessageShown()
        }
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding).padding(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            when (val status = state.status) {
                HvacStatus.Connecting -> CircularProgressIndicator()
                is HvacStatus.Unavailable -> Text(
                    text = "Climate control unavailable\n\n${status.reason}",
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                )
                HvacStatus.Ready -> ClimatePanel(state, onTemperatureStep, onFanStep, onAcToggle, onPowerToggle)
            }
        }
    }
}

@Composable
private fun ClimatePanel(
    state: HvacUiState,
    onTemperatureStep: (HvacZone, Int) -> Unit,
    onFanStep: (Int) -> Unit,
    onAcToggle: () -> Unit,
    onPowerToggle: () -> Unit,
) {
    val enabled = state.cabinControlsEnabled
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        state.zones.firstOrNull { it.zone == HvacZone.DRIVER }?.let {
            ZoneControl(it, onTemperatureStep)
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            ToggleButton(label = if (state.powerOn) "Climate ON" else "Climate OFF", on = state.powerOn, enabled = true, onClick = onPowerToggle)
            ToggleButton(label = "A/C", on = state.acOn, enabled = enabled, onClick = onAcToggle)
            Row(verticalAlignment = Alignment.CenterVertically) {
                StepButton("–", enabled && state.canFanDown) { onFanStep(-1) }
                Text(
                    text = "Fan ${state.fanSpeed ?: "–"}",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
                StepButton("+", enabled && state.canFanUp) { onFanStep(+1) }
            }
        }

        state.zones.firstOrNull { it.zone == HvacZone.PASSENGER }?.let {
            ZoneControl(it, onTemperatureStep)
        }
    }
}

@Composable
private fun ZoneControl(zone: ZoneUiState, onStep: (HvacZone, Int) -> Unit) {
    val enabled = zone.enabled
    Card {
        Column(
            modifier = Modifier.padding(24.dp).width(220.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = if (zone.zone == HvacZone.DRIVER) "Driver" else "Passenger",
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(Modifier.height(16.dp))
            StepButton("+", enabled && zone.canIncrease) { onStep(zone.zone, +1) }
            Text(
                text = zone.setpoint?.let { String.format(Locale.US, "%.1f°", it) } ?: "–",
                fontSize = 56.sp,
                modifier = Modifier.padding(vertical = 16.dp),
            )
            StepButton("–", enabled && zone.canDecrease) { onStep(zone.zone, -1) }
        }
    }
}

@Composable
private fun StepButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(TouchTarget)) {
        Text(label, fontSize = 36.sp)
    }
}

@Composable
private fun ToggleButton(label: String, on: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val modifier = Modifier.width(240.dp).height(TouchTarget)
    if (on) {
        Button(onClick = onClick, enabled = enabled, modifier = modifier) { Text(label, fontSize = 24.sp) }
    } else {
        FilledTonalButton(onClick = onClick, enabled = enabled, modifier = modifier) { Text(label, fontSize = 24.sp) }
    }
}

@Preview(widthDp = 1280, heightDp = 720)
@Composable
private fun HvacScreenPreview() {
    MaterialTheme(colorScheme = darkColorScheme()) {
        HvacScreen(
            state = HvacUiState(
                status = HvacStatus.Ready,
                powerOn = true,
                cabinControlsEnabled = true,
                acOn = true,
                fanSpeed = 3,
                canFanUp = true,
                canFanDown = true,
                zones = listOf(
                    ZoneUiState(HvacZone.DRIVER, 21.5f, enabled = true, canIncrease = true, canDecrease = true),
                    ZoneUiState(HvacZone.PASSENGER, 23.0f, enabled = false, canIncrease = true, canDecrease = true),
                ),
            ),
            onTemperatureStep = { _, _ -> },
            onFanStep = {},
            onAcToggle = {},
            onPowerToggle = {},
            onMessageShown = {},
        )
    }
}
