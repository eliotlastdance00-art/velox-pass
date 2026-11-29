package tm.veloxpass.feature.sniper

import android.content.Context
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import tm.veloxpass.core.data.SniperServiceController
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SniperForegroundServiceController @Inject constructor(
    @ApplicationContext private val context: Context,
) : SniperServiceController {
    override fun startTask(taskId: Long) = SniperForegroundService.startTask(context, taskId)
    override fun stopTask(taskId: Long) = SniperForegroundService.stopTask(context, taskId)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SniperServiceModule {
    @Binds
    @Singleton
    abstract fun bindSniperServiceController(
        impl: SniperForegroundServiceController,
    ): SniperServiceController
}
