package com.admoss.reelio

import android.content.Context
import android.content.res.Configuration
import android.view.View
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import java.util.Locale

/** لغة التطبيق: لغة التليفون (الافتراضي) أو عربي أو إنجليزي */
object AppLocale {
    private const val PREFS = "reelio"
    private const val KEY = "lang"
    @Volatile private var ctx: Context? = null
    @Volatile private var fallback: Context? = null

    fun mode(c: Context): String =
        (c.applicationContext ?: c).getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "system") ?: "system"

    fun set(c: Context, mode: String) {
        (c.applicationContext ?: c).getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, mode).apply()
    }

    /** بيتنادى من attachBaseContext: بيرجّع Context بلغة التطبيق المختارة */
    fun wrap(base: Context): Context {
        fallback = base
        val locale = when (mode(base)) {
            "ar" -> Locale("ar")
            "en" -> Locale.ENGLISH
            else -> null
        }
        val result = if (locale == null) base else {
            Locale.setDefault(locale)
            val cfg = Configuration(base.resources.configuration)
            cfg.setLocale(locale)
            cfg.setLayoutDirection(locale)
            base.createConfigurationContext(cfg)
        }
        ctx = result
        return result
    }

    fun isRtl(): Boolean {
        val c = ctx ?: fallback ?: return false
        return c.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
    }

    fun text(@StringRes id: Int, vararg args: Any?): String {
        val c = ctx ?: fallback ?: return ""
        return c.getString(id, *args)
    }
}

/** نص مترجم حسب لغة التطبيق */
fun S(@StringRes id: Int, vararg args: Any?): String = AppLocale.text(id, *args)

/** اتجاه الواجهة: يمين لشمال للعربي، وشمال ليمين للإنجليزي */
@Composable
fun Dir(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalLayoutDirection provides if (AppLocale.isRtl()) LayoutDirection.Rtl else LayoutDirection.Ltr,
        content = content
    )
}
