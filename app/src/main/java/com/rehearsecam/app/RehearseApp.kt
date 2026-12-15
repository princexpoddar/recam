package com.rehearsecam.app

import android.app.Application
import com.rehearsecam.contracts.Engine
import dagger.Provides
import com.rehearsecam.engine.DefaultEngine
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.components.SingletonComponent

@HiltAndroidApp
class RehearseApp : Application()

@Module
@InstallIn(SingletonComponent::class)
object EngineModule {
    @Provides fun engine(): Engine = DefaultEngine()
}
