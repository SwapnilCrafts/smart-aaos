package com.swapnil.smart.aaos.hvac.di

import com.swapnil.smart.aaos.hvac.audio.CarAudioController
import com.swapnil.smart.aaos.hvac.audio.CarAudioServiceController
import com.swapnil.smart.aaos.hvac.data.CarHvacController
import com.swapnil.smart.aaos.hvac.data.HvacController
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import javax.inject.Qualifier

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class IoDispatcher

@Module
@InstallIn(SingletonComponent::class)
abstract class HvacModule {

    @Binds
    abstract fun bindHvacController(impl: CarHvacController): HvacController

    @Binds
    abstract fun bindCarAudioController(impl: CarAudioServiceController): CarAudioController

    companion object {
        @Provides
        @IoDispatcher
        fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO
    }
}
