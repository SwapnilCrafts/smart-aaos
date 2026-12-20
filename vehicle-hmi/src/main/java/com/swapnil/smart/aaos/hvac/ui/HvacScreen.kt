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
import com.swapnil.smart.aaos.core.climate.HvacPresenter
import com.swapnil.smart.aaos.core.climate.HvacStatus
import com.swapnil.smart.aaos.core.climate.HvacUiState
import com.swapnil.smart.aaos.core.climate.HvacZone
import com.swapnil.smart.aaos.core.climate.ZoneUiState
import java.util.Locale

/** Car touch targets are larger than phone ones: gloves, vibration, glance-only use. */
private val TouchTarget = 88.dp

@Composable
fun HvacRoute(viewModel: HvacViewModel = hiltViewModel()) {
    val presenter = viewModel.presenter
    val state by presenter.uiState.collectAsStateWithLifecycle()
    HvacScreen(
        state = state,
        onTemperatureStep = presenter::onTemperatureStep,
        onFanStep = presenter::onFanStep,
        onAcToggle = presenter::onAcToggle,
        onPowerToggle = presenter::onPowerToggle,
        onMessageShown = presenter::onMessageShown,
    )
}

@Composable
fun HvacScreen(
    state: HvacUiState,
    onTemperatureStep: (HvacZone, Int) -> Unit,
    onFanStep: (HvacZone, Int) -> Unit,
    onAcToggle: (HvacZone) -> Unit,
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
    onFanStep: (HvacZone, Int) -> Unit,
    onAcToggle: (HvacZone) -> Unit,
    onPowerToggle: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        state.zone(HvacZone.DRIVER)?.let { ZoneControl(it, onTemperatureStep, onFanStep, onAcToggle) }

        ToggleButton(
            label = if (state.powerOn) "Climate ON" else "Climate OFF",
            on = state.powerOn,
            enabled = true,
            onClick = onPowerToggle,
        )

        state.zone(HvacZone.PASSENGER)?.let { ZoneControl(it, onTemperatureStep, onFanStep, onAcToggle) }
    }
}

/** One seat's controls. HVAC_TEMPERATURE_SET, _FAN_SPEED and _AC_ON are all per seat. */
@Composable
private fun ZoneControl(
    zone: ZoneUiState,
    onTemperatureStep: (HvacZone, Int) -> Unit,
    onFanStep: (HvacZone, Int) -> Unit,
    onAcToggle: (HvacZone) -> Unit,
) {
    val enabled = zone.enabled
    Card {
        Column(
            modifier = Modifier.padding(24.dp).width(300.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(text = HvacPresenter.zoneLabel(zone.zone), style = MaterialTheme.typography.titleLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                StepButton("–", enabled && zone.canDecrease) { onTemperatureStep(zone.zone, -1) }
                Text(
                    text = zone.setpoint?.let { String.format(Locale.US, "%.1f°", it) } ?: "–",
                    fontSize = 44.sp,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                StepButton("+", enabled && zone.canIncrease) { onTemperatureStep(zone.zone, +1) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                StepButton("–", enabled && zone.canFanDown) { onFanStep(zone.zone, -1) }
                Text(
                    text = "Fan ${zone.fanSpeed ?: "–"}",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                StepButton("+", enabled && zone.canFanUp) { onFanStep(zone.zone, +1) }
            }
            Spacer(Modifier.height(4.dp))
            ToggleButton(
                label = "A/C",
                on = zone.acOn == true,
                enabled = enabled && zone.acOn != null,
                onClick = { onAcToggle(zone.zone) },
            )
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
                zones = listOf(
                    ZoneUiState(
                        HvacZone.DRIVER, 21.5f, enabled = true, canIncrease = true, canDecrease = true,
                        acOn = true, fanSpeed = 3, canFanUp = true, canFanDown = true,
                    ),
                    ZoneUiState(
                        HvacZone.PASSENGER, 23.0f, enabled = false, canIncrease = true, canDecrease = true,
                        acOn = false, fanSpeed = 2, canFanUp = true, canFanDown = true,
                    ),
                ),
            ),
            onTemperatureStep = { _, _ -> },
            onFanStep = { _, _ -> },
            onAcToggle = {},
            onPowerToggle = {},
            onMessageShown = {},
        )
    }
}
