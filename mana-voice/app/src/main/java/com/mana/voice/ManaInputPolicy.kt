package com.mana.voice

import android.text.InputType
import android.view.inputmethod.EditorInfo

/** Input-field privacy and autocorrection policy shared by the IME service and unit tests. */
internal object ManaInputPolicy {
    fun isSensitive(inputType: Int, imeOptions: Int): Boolean {
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        val inputClass = inputType and InputType.TYPE_MASK_CLASS
        val textPassword = inputClass == InputType.TYPE_CLASS_TEXT && variation in setOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
        )
        val numericPassword = inputClass == InputType.TYPE_CLASS_NUMBER &&
            variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
        val noPersonalizedLearning =
            imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        return textPassword || numericPassword || noPersonalizedLearning
    }

    fun allowsAutoReplace(inputType: Int, imeOptions: Int): Boolean {
        if (isSensitive(inputType, imeOptions)) return false
        if ((inputType and InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return false
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        return variation !in setOf(
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_URI
        )
    }
}
