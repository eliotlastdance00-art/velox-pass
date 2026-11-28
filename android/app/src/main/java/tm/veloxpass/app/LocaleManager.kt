package tm.veloxpass.app

import android.content.Context
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.view.ContextThemeWrapper
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import tm.veloxpass.core.model.AppLanguage
import java.util.Locale

object LocaleManager {
    fun applyAppLocale(language: AppLanguage) {
        runCatching {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language.tag))
        }
    }

    fun localizedContext(base: Context, language: AppLanguage): Context {
        val locale = Locale(language.tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        val localizedResources = base.createConfigurationContext(config).resources
        return object : ContextThemeWrapper(base, R.style.Theme_VeloxPass) {
            override fun getResources(): Resources = localizedResources
            override fun getAssets(): AssetManager = localizedResources.assets
        }
    }
}
