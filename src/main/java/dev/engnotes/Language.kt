package dev.engnotes

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import java.util.Locale

enum class Language(val tag: String, val autonym: String) {
    EN("en", "English"),
    HI("hi", "हिन्दी"),
    PT("pt-BR", "Português (Brasil)"),
    ES("es", "Español"),
    IT("it", "Italiano"),
    FR("fr", "Français"),
    DE("de", "Deutsch"),
    EL("el", "Ελληνικά"),
    TR("tr", "Türkçe"),
    FA("fa", "فارسی"),
    AR("ar", "العربية"),
    RU("ru", "Русский"),
    UK("uk", "Українська"),
    ZH("zh-Hans", "简体中文"),
    JA("ja", "日本語"),
    KO("ko", "한국어");

    // Scope the locale to our resources. Neither window nor its input connection is replaced.
    fun resourcesFor(context: Context): Resources {
        val configuration = Configuration(context.resources.configuration)
        configuration.setLocale(Locale.forLanguageTag(tag))
        return context.createConfigurationContext(configuration).resources
    }
}
