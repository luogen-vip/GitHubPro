package com.luogen.ghpro.ui

import android.content.Context
import android.content.res.Configuration
import com.luogen.ghpro.data.AppLocales

object LocaleCompat {
    fun wrap(ctx: Context, code: String): Context {
        val locale = AppLocales.localeFor(code)
        val config = Configuration(ctx.resources.configuration)
        config.setLocale(locale)
        // 阿拉伯语等 RTL 语言需要同步设置布局方向，否则界面仍是左到右排版。
        config.setLayoutDirection(locale)
        return ctx.createConfigurationContext(config)
    }
}
