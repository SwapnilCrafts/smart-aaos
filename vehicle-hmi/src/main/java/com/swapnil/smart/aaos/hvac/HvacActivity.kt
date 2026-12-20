package com.swapnil.smart.aaos.hvac

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import com.swapnil.smart.aaos.hvac.ui.VehicleHmiApp
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class HvacActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                VehicleHmiApp()
            }
        }
    }
}
