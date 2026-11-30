package com.narra.browser

import android.app.Application

class BrowserApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        UserScripts.init(this)
        AdBlocker.load(this)
        YoutubeRules.load(this)
        YoutubeRules.maybeAutoUpdate(this)
    }
}
