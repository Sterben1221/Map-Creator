package com.mapcreator.app

import android.content.ComponentCallbacks2
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.mapcreator.ui.App
import com.mapcreator.ui.Root

/** Punto de entrada. Los exportadores de motores propios se registran acá con ExporterRegistry.register(...). */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        App.init(applicationContext)
        setContent { Root() }
    }

    override fun onResume() { super.onResume(); App.view3d?.onResume(); App.view3d?.refresh() }

    /** Al salir de la aplicación se detiene el dibujo y se crea la copia de recuperación. */
    override fun onPause() { App.view3d?.onPause(); App.autosaveNow(); super.onPause() }

    override fun onTrimMemory(level: Int) { super.onTrimMemory(level); if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) App.onLowMemory() }
}
