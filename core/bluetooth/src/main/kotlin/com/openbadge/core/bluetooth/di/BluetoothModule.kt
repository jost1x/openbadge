package com.openbadge.core.bluetooth.di

import android.content.Context
import com.openbadge.core.protocol.transport.BadgeTransport
import com.openbadge.core.bluetooth.nordic.NordicBadgeTransport
import com.openbadge.core.common.di.ApplicationScope
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import no.nordicsemi.kotlin.ble.client.android.CentralManager
import no.nordicsemi.kotlin.ble.client.android.native
import no.nordicsemi.kotlin.ble.environment.android.NativeAndroidEnvironment
import javax.inject.Singleton

/**
 * Wires the Nordic BLE stack. `neverForLocation` is declared because
 * BLUETOOTH_SCAN is requested with that flag in the manifest, so no location
 * permission is needed for scanning on Android 12+.
 *
 * The environment registers broadcast receivers; as a singleton it lives for
 * the whole process, which is the intended scope for an app whose core
 * feature is BLE.
 */
@Module
@InstallIn(SingletonComponent::class)
object BluetoothProvideModule {

    @Provides
    @Singleton
    fun provideEnvironment(
        @ApplicationContext context: Context,
    ): NativeAndroidEnvironment = NativeAndroidEnvironment.getInstance(
        context = context,
        isNeverForLocationFlagSet = true,
    )

    @Provides
    @Singleton
    fun provideCentralManager(
        environment: NativeAndroidEnvironment,
        @ApplicationScope scope: CoroutineScope,
    ): CentralManager = CentralManager.Factory.native(environment, scope)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class BluetoothBindModule {

    @Binds
    @Singleton
    abstract fun bindBadgeTransport(impl: NordicBadgeTransport): BadgeTransport
}
