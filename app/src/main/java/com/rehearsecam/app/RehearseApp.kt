package com.rehearsecam.app

import android.app.Application
import com.rehearsecam.contracts.Engine
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.components.SingletonComponent

@HiltAndroidApp
class RehearseApp : Application()

@Module
@InstallIn(SingletonComponent::class)
abstract class EngineModule {
    @Binds abstract fun bindEngine(fake: FakeEngine): Engine
}
