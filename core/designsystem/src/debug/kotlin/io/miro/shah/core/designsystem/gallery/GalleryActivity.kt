package io.miro.shah.core.designsystem.gallery

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier

/**
 * Debug-only gallery host. Exported so a reviewer can open it with
 * `adb shell am start -n io.miro.shah.debug/io.miro.shah.core.designsystem.gallery.GalleryActivity`.
 * Optional extra `dark` (boolean) forces the dark theme.
 */
class GalleryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val forceDark = if (intent.hasExtra("dark")) intent.getBooleanExtra("dark", false) else null
        setContent {
            if (forceDark != null) GalleryTheme(darkTheme = forceDark) { ComponentGallery(Modifier.fillMaxSize().safeDrawingPadding()) }
            else GalleryTheme { ComponentGallery(Modifier.fillMaxSize().safeDrawingPadding()) }
        }
    }
}
