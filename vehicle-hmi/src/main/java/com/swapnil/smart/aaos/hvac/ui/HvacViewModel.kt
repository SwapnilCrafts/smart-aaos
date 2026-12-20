package com.swapnil.smart.aaos.hvac.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.swapnil.smart.aaos.core.audio.AudioPresenter
import com.swapnil.smart.aaos.core.audio.CarAudioController
import com.swapnil.smart.aaos.core.climate.HvacController
import com.swapnil.smart.aaos.core.climate.HvacPresenter
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/**
 * The logic lives in :vehicle-core's presenters, shared with Smart AAOS. These
 * ViewModels only give a presenter a scope that survives configuration
 * changes, and make it injectable with hiltViewModel().
 */
@HiltViewModel
class HvacViewModel @Inject constructor(controller: HvacController) : ViewModel() {
    val presenter = HvacPresenter(controller, viewModelScope)
}

@HiltViewModel
class AudioViewModel @Inject constructor(controller: CarAudioController) : ViewModel() {
    val presenter = AudioPresenter(controller, viewModelScope)
}
