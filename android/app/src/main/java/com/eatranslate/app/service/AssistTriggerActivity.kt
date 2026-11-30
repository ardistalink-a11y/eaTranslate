package com.eatranslate.app.service

import android.app.Activity
import android.os.Bundle

/**
 * Handles Android's Assist gesture (long-press Home / corner swipe) when the user sets
 * eaTranslate as their Digital Assistant app in Android Settings.
 */
class AssistTriggerActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ScreenTranslatorCoordinator.triggerSmartTranslate(applicationContext)
        finish()
    }
}
