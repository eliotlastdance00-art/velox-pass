package tm.veloxpass.app

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import tm.veloxpass.core.model.AppFeatureConfig
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object VeloxAppModule {

    @Provides
    @Singleton
    fun provideAppFeatureConfig(): AppFeatureConfig = AppFeatureConfig(
        licenseGateEnabled = BuildConfig.LICENSE_GATE_ENABLED,
    )
}
