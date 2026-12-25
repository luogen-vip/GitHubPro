package com.luogen.ghpro.data

import android.content.Context
import java.util.Locale

/**
 * 应用可选择的界面语言。
 *
 * [translateCode] 对应翻译器支持的语言代码；为空时表示该语言暂不映射自动翻译目标，
 * 保留用户当前已选翻译语言，避免把翻译目标强行改成不支持的代码。
 */
data class AppLocale(
    val code: String,
    val nativeName: String,
    val languageTag: String?,
    val translateCode: String?
)

object AppLocales {
    const val SYSTEM = "system"

    val all: List<AppLocale> = listOf(
        AppLocale(SYSTEM, "System default", null, null),
        AppLocale("zh-CN", "简体中文", "zh-CN", "zh-CN"),
        AppLocale("zh-TW", "繁體中文", "zh-TW", "zh-TW"),
        AppLocale("en", "English", "en", "en"),
        AppLocale("ja", "日本語", "ja", null),
        AppLocale("ko", "한국어", "ko", null),
        AppLocale("ru", "Русский", "ru", null),
        AppLocale("de", "Deutsch", "de", null),
        AppLocale("th", "ไทย", "th", null),
        AppLocale("fr", "Français", "fr", null),
        AppLocale("pt", "Português", "pt", null),
        AppLocale("es", "Español", "es", null),
        AppLocale("ar", "العربية", "ar", null)
    )

    fun byCode(code: String?): AppLocale =
        all.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: all.first()

    fun systemCode(ctx: Context): String {
        val locale: Locale = ctx.resources.configuration.locales[0] ?: Locale.getDefault()
        val language = locale.language ?: "en"
        if (!language.startsWith("zh", ignoreCase = true)) return language
        val script = locale.script
        return if (script.equals("Hant", ignoreCase = true)) "zh-TW" else "zh-CN"
    }

    /** 把用户选择解析成实际语言代码；system 跟随当前系统语言。 */
    fun resolvedCode(ctx: Context): String {
        val saved = Cfg.language
        return if (saved.equals(SYSTEM, ignoreCase = true)) systemCode(ctx) else byCode(saved).code
    }

    fun localeFor(code: String): Locale {
        val locale = byCode(code)
        val tag = locale.languageTag ?: return Locale.getDefault()
        return Locale.forLanguageTag(tag)
    }

    fun translateCodeFor(code: String): String? = byCode(code).translateCode
}
