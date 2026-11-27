package tm.veloxpass.app

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import tm.veloxpass.core.data.VeloxRepository
import javax.inject.Inject

@HiltAndroidApp
class VeloxApplication : Application() {

    @Inject
    lateinit var repo: VeloxRepository

    override fun onCreate() {
        super.onCreate()
        repo.initEngine()
    }
}
