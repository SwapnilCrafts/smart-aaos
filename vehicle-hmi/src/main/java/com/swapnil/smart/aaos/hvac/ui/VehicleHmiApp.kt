package com.swapnil.smart.aaos.hvac.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swapnil.smart.aaos.hvac.audio.AudioRoute

private val tabs = listOf("Climate", "Audio")

/** Top level of the vehicle HMI app: one tab per vehicle domain. */
@Composable
fun VehicleHmiApp() {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    Column {
        TabRow(selectedTabIndex = selected) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = selected == index,
                    onClick = { selected = index },
                    text = { Text(title, fontSize = 22.sp, modifier = Modifier.padding(vertical = 12.dp)) },
                )
            }
        }
        when (selected) {
            0 -> HvacRoute()
            else -> AudioRoute()
        }
    }
}
