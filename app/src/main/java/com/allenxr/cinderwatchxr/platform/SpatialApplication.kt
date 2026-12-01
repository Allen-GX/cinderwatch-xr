package com.allenxr.cinderwatchxr.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import com.allenxr.cinderwatchxr.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
