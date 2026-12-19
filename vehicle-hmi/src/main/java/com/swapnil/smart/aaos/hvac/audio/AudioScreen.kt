package com.swapnil.smart.aaos.hvac.audio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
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
import com.swapnil.smart.aaos.core.audio.AudioStatus
import com.swapnil.smart.aaos.core.audio.AudioUiState
import com.swapnil.smart.aaos.core.audio.GroupKey
import com.swapnil.smart.aaos.core.audio.VolumeGroupUi
import com.swapnil.smart.aaos.core.audio.ZoneTab
import com.swapnil.smart.aaos.hvac.ui.AudioViewModel
import kotlin.math.roundToInt

@Composable
fun AudioRoute(viewModel: AudioViewModel = hiltViewModel()) {
    val presenter = viewModel.presenter
    val state by presenter.uiState.collectAsStateWithLifecycle()
    AudioScreen(
        state = state,
        onZoneSelected = presenter::onZoneSelected,
        onVolumeChange = presenter::onVolumeChange,
        onVolumeChangeFinished = presenter::onVolumeChangeFinished,
        onMuteToggle = presenter::onMuteToggle,
        onMessageShown = presenter::onMessageShown,
    )
}

@Composable
fun AudioScreen(
    state: AudioUiState,
    onZoneSelected: (Int) -> Unit,
    onVolumeChange: (GroupKey, Int) -> Unit,
    onVolumeChangeFinished: (GroupKey) -> Unit,
    onMuteToggle: (GroupKey) -> Unit,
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
        Box(Modifier.fillMaxSize().padding(padding).padding(horizontal = 32.dp, vertical = 16.dp)) {
            when (val status = state.status) {
                AudioStatus.Connecting -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is AudioStatus.Unavailable -> Text(
                    text = "Audio settings unavailable\n\n${status.reason}",
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center),
                )
                AudioStatus.Ready -> Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        state.zones.forEach { zone ->
                            FilterChip(
                                selected = zone.id == state.selectedZone,
                                onClick = { onZoneSelected(zone.id) },
                                label = { Text(zone.label, fontSize = 20.sp, modifier = Modifier.padding(8.dp)) },
                            )
                        }
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(state.groups, key = { "${it.key.zoneId}/${it.key.groupId}" }) { group ->
                            VolumeGroupRow(group, onVolumeChange, onVolumeChangeFinished, onMuteToggle)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VolumeGroupRow(
    group: VolumeGroupUi,
    onVolumeChange: (GroupKey, Int) -> Unit,
    onVolumeChangeFinished: (GroupKey) -> Unit,
    onMuteToggle: (GroupKey) -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.width(260.dp)) {
                Text(group.title, style = MaterialTheme.typography.titleLarge)
                Text(
                    text = group.usages + if (group.attenuated) "  · ducked" else "",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                )
            }
            val range = group.min.toFloat()..group.max.toFloat()
            Slider(
                value = group.value.toFloat(),
                onValueChange = { onVolumeChange(group.key, it.roundToInt()) },
                onValueChangeFinished = { onVolumeChangeFinished(group.key) },
                valueRange = range,
                steps = (group.max - group.min - 1).coerceAtLeast(0),
                enabled = group.enabled && !group.muted,
                modifier = Modifier.weight(1f).height(64.dp).padding(horizontal = 16.dp),
            )
            Text(
                text = group.value.toString(),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.width(48.dp),
            )
            val muteModifier = Modifier.width(140.dp).height(64.dp)
            if (group.muted) {
                Button(onClick = { onMuteToggle(group.key) }, enabled = group.enabled, modifier = muteModifier) {
                    Text("Unmute", fontSize = 18.sp)
                }
            } else {
                OutlinedButton(onClick = { onMuteToggle(group.key) }, enabled = group.enabled, modifier = muteModifier) {
                    Text("Mute", fontSize = 18.sp)
                }
            }
        }
    }
}

@Preview(widthDp = 1280, heightDp = 720)
@Composable
private fun AudioScreenPreview() {
    MaterialTheme(colorScheme = darkColorScheme()) {
        AudioScreen(
            state = AudioUiState(
                status = AudioStatus.Ready,
                zones = listOf(ZoneTab(0, "Cabin"), ZoneTab(1, "Rear 1"), ZoneTab(2, "Rear 2")),
                selectedZone = 0,
                groups = listOf(
                    VolumeGroupUi(GroupKey(0, 0), "Media", "Media, Game, Unknown", 24, 0, 40, false, true, false),
                    VolumeGroupUi(GroupKey(0, 1), "Navigation", "Navigation, Assistant", 30, 0, 40, false, true, true),
                    VolumeGroupUi(GroupKey(0, 2), "Calls", "Calls, Ringtone", 18, 0, 40, true, true, false),
                ),
            ),
            onZoneSelected = {},
            onVolumeChange = { _, _ -> },
            onVolumeChangeFinished = {},
            onMuteToggle = {},
            onMessageShown = {},
        )
    }
}
