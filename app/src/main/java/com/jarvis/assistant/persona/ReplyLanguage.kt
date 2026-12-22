package com.jarvis.assistant.persona

import java.util.Locale

/**
 * The language Jarvis listens to and answers in. English and Hindi modes answer in English (only the listening
 * changes for Hindi: Google's recognizer). Korean mode listens with Google's Korean recognizer and answers in
 * Korean, spoken with Android's Korean text-to-speech voice.
 */
object ReplyLanguage {

    /** One line for the model, given with every request. [speechLanguage] is "en", "hi" or "ko" (see Settings). */
    fun instruction(speechLanguage: String): String = when (speechLanguage) {
        "hi" ->
            "The user may speak Hindi or Hinglish. Understand it, but always answer in English, in Latin letters, " +
                "because your voice speaks English only."
        "ko" ->
            "The user speaks Korean. Understand Korean requests, including app names, contact names and screen " +
                "labels written in Korean (for example 카카오톡, 카톡, 전송). Always answer in Korean (Hangul), " +
                "because your voice speaks Korean only. Keep replies natural and brief."
        else ->
            "Always answer in English, even when the request, the screen or earlier messages contain Hindi or another language."
    }

    /**
     * The language Google's recognizer listens for. English is asked for by name: left unset, the recognizer uses the
     * phone's language, so a phone set to Hindi heard English commands as Hindi.
     */
    fun recognizerTag(speechLanguage: String, phone: Locale = Locale.getDefault()): String = when (speechLanguage) {
        "hi" -> "hi-IN"
        "ko" -> "ko-KR"
        else -> englishTag(phone)
    }

    /** The language Android's text-to-speech voice speaks in. Korean replies get the phone's Korean voice. */
    fun ttsLocale(speechLanguage: String): Locale = when (speechLanguage) {
        "ko" -> Locale.KOREAN
        else -> Locale.forLanguageTag(englishTag())
    }

    /** English for the phone's region where that is a common variant (India, UK...), otherwise US English. */
    fun englishTag(phone: Locale = Locale.getDefault()): String = when {
        phone.language == "en" && phone.country.isNotEmpty() -> "en-${phone.country}"
        phone.country == "IN" -> "en-IN"
        else -> "en-US"
    }
}
