package com.example.rtoct.ui

import com.google.mlkit.nl.translate.TranslateLanguage
import java.util.Locale

enum class SupportedLanguage(
    val displayName: String,
    val mlKitCode: String,
    val speechCode: String,
    val locale: Locale
) {
    ENGLISH("English", TranslateLanguage.ENGLISH, "en-US", Locale("en", "US")),
    HINDI("Hindi", TranslateLanguage.HINDI, "hi-IN", Locale("hi", "IN")),
    MARATHI("Marathi", TranslateLanguage.MARATHI, "mr-IN", Locale("mr", "IN"));

    companion object {
        fun fromName(name: String): SupportedLanguage {
            return values().find { it.name == name } ?: ENGLISH
        }
    }
}
