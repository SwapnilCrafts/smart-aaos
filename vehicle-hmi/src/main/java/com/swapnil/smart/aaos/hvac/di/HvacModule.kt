package com.swapnil.smart.aaos.hvac.di

import android.content.Context
import com.swapnil.smart.aaos.core.audio.CarAudioController
import com.swapnil.smart.aaos.core.audio.CarAudioServiceController
import com.swapnil.smart.aaos.core.climate.CarHvacController
import com.swapnil.smart.aaos.core.climate.HvacController
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class IoDispatcher

/**
 * The :vehicle-core controllers carry no DI annotations (Smart AAOS has no
 * Hilt), so they are provided here. @Singleton matters: each one opens a Car
 * connection and a property subscription.
 */
@Module
@InstallIn(SingletonComponent::class)
object HvacModule {

    @Provides
    @IoDispatcher
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

    @Provides
    @Singleton
    fun provideHvacController(
        @ApplicationContext context: Context,
        @IoDispatcher io: CoroutineDispatcher,
    ): HvacController = CarHvacController(context, io)

    @Provides
    @Singleton
    fun provideCarAudioController(
        @ApplicationContext context: Context,
        @IoDispatcher io: CoroutineDispatcher,
    ): CarAudioController = CarAudioServiceController(context, io)
}
