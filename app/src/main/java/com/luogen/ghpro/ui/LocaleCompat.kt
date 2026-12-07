package com.luogen.ghpro.ui

import android.content.Context
import android.content.res.Configuration
import com.luogen.ghpro.data.AppLocales

object LocaleCompat {
    fun wrap(ctx: Context, code: String): Context {
        val locale = AppLocales.localeFor(code)
        val config = Configuration(ctx.resources.configuration)
        config.setLocale(locale)
        return ctx.createConfigurationContext(config)
    }
}
