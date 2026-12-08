package tm.veloxpass.app

import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import tm.veloxpass.core.designsystem.VeloxPassTheme
import tm.veloxpass.core.security.SettingsStore

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun attachBaseContext(newBase: Context) {
        val saved = SettingsStore.readSavedLanguage(newBase)
        super.attachBaseContext(LocaleManager.localizedContext(newBase, saved))
    }

    override fun onResume() {
        super.onResume()
        // Returning from the bank/3DS page: ask the bank whether we were paid.
        viewModel.onAppForegrounded()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

        setContent {
            val lang by viewModel.language.collectAsStateWithLifecycle()
            val localizedContext = remember(lang) {
                LocaleManager.localizedContext(this, lang)
            }
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedContext.resources.configuration,
            ) {
                VeloxPassTheme {
                    VeloxRootScreen(vm = viewModel)
                }
            }
        }
    }
}
