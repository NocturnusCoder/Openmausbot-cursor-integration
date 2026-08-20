package com.openmausbot.companion

import android.app.Application

class OpenMausApp : Application() {
    lateinit var session: Session
        private set

    override fun onCreate() {
        super.onCreate()
        session = Session(this)
    }
}
