package com.misatv.compose

import android.app.Application
import com.misatv.compose.data.Repository

class MisaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Repository.get(this)
    }
}
