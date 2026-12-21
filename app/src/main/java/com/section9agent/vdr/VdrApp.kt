package com.section9agent.vdr

import android.app.Application
import com.section9agent.vdr.engine.Http

class VdrApp : Application() {
    lateinit var prefs: Prefs
        private set
    lateinit var drives: DriveManager
        private set
    val player = Player()

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        drives = DriveManager(this)
        Http.userAgent = "VirtualDiscRipper/${BuildConfig.VERSION_NAME} ( https://github.com/${BuildConfig.GITHUB_REPO} )"
        RipService.ensureChannel(this)
    }
}
