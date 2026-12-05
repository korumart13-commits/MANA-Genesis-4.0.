package com.mana.voice

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManaInputPolicyTest {
    @Test fun protectsTextPasswords() {
        assertTrue(ManaInputPolicy.isSensitive(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, 0
        ))
        assertTrue(ManaInputPolicy.isSensitive(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, 0
        ))
    }

    @Test fun protectsNumericPinFields() {
        assertTrue(ManaInputPolicy.isSensitive(
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD, 0
        ))
    }

    @Test fun respectsNoPersonalizedLearningFlag() {
        assertTrue(ManaInputPolicy.isSensitive(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_NORMAL,
            EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        ))
    }

    @Test fun disablesAutoReplaceForVisibleAndWebPasswords() {
        assertFalse(ManaInputPolicy.allowsAutoReplace(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, 0
        ))
        assertFalse(ManaInputPolicy.allowsAutoReplace(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, 0
        ))
    }

    @Test fun disablesAutoReplaceWhenNoPersonalizedLearningIsRequested() {
        assertFalse(ManaInputPolicy.allowsAutoReplace(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_NORMAL,
            EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        ))
    }

    @Test fun autocorrectionIsAllowedOnlyForOrdinaryText() {
        assertTrue(ManaInputPolicy.allowsAutoReplace(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_NORMAL, 0
        ))
        assertFalse(ManaInputPolicy.allowsAutoReplace(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 0
        ))
        assertFalse(ManaInputPolicy.allowsAutoReplace(
            InputType.TYPE_CLASS_NUMBER, 0
        ))
        assertFalse(ManaInputPolicy.allowsAutoReplace(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, 0
        ))
    }
}
