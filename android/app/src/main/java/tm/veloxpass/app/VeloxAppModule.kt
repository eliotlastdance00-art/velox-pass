package tm.veloxpass.app

import dagger.Module
import dagger.Provides
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import tm.veloxpass.core.model.AppFeatureConfig
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object VeloxAppModule {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface AppFeatureEntryPoint {
        fun appFeatureConfig(): AppFeatureConfig
    }

    @Provides
    @Singleton
    fun provideAppFeatureConfig(): AppFeatureConfig = AppFeatureConfig(
        licenseGateEnabled = BuildConfig.LICENSE_GATE_ENABLED,
    )
}
