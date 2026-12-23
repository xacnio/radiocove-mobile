package dev.xacnio.radiocove.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** Translations from the Rust core, keyed `section.key`; reading [t] recomposes on language change. */
object Strings {
    var language by mutableStateOf("en")
        private set
    private var table by mutableStateOf<Map<String, String>>(emptyMap())

    fun load(chosen: String?) {
        val code = uniffi.radiocove_mobile.resolveLanguage(chosen, Locale.getDefault().toLanguageTag())
        table = uniffi.radiocove_mobile.strings(code)
        language = code
    }

    /** The text for [key], or [fallback] (English) when no file has it. */
    fun t(key: String, fallback: String = key, vararg args: Pair<String, Any>): String {
        var text = table[key] ?: fallback
        for ((name, value) in args) text = text.replace("{{$name}}", value.toString())
        return text
    }

    val locale: Locale get() = Locale.forLanguageTag(language)
}

fun t(key: String, fallback: String = key, vararg args: Pair<String, Any>): String = Strings.t(key, fallback, *args)
