package com.dristi.app

import android.app.Application
import com.dristi.app.di.AppContainer

class DristiApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}
