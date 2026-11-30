package com.eatranslate.app

import android.app.Application
import com.eatranslate.app.core.GeminiClient
import com.eatranslate.app.core.OcrEngine
import com.eatranslate.app.data.ConfigRepository
import com.eatranslate.app.data.HistoryStore

class EaTranslateApplication : Application() {

    lateinit var configRepo: ConfigRepository
        private set
    lateinit var historyStore: HistoryStore
        private set
    lateinit var geminiClient: GeminiClient
        private set
    lateinit var ocrEngine: OcrEngine
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        configRepo = ConfigRepository(this)
        historyStore = HistoryStore(this)
        geminiClient = GeminiClient()
        ocrEngine = OcrEngine()
    }

    companion object {
        lateinit var instance: EaTranslateApplication
            private set
    }
}
