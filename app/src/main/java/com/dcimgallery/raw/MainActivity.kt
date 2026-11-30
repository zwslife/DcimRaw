package com.dcimgallery.raw

import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import com.dcimgallery.raw.ui.AppRoot
import com.dcimgallery.raw.ui.CrashReportDialog
import com.dcimgallery.raw.ui.PrivacyGate
import com.dcimgallery.raw.ui.theme.AppTheme
import com.dcimgallery.raw.ui.theme.appColorScheme

class MainActivity : ComponentActivity() {
    private var windowDark: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val systemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        updateWindowAppearance(systemDark)

        setContent {
            val dark = isSystemInDarkTheme()
            SideEffect { if (windowDark != dark) updateWindowAppearance(dark) }
            AppTheme(dark) {
                PrivacyGate {
                    AppRoot()
                    CrashReportDialog()
                }
            }
        }
    }

    private fun updateWindowAppearance(dark: Boolean) {
        windowDark = dark
        val colors = appColorScheme(dark)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
            navigationBarStyle = SystemBarStyle.auto(colors.surface.toArgb(), colors.background.toArgb()) { dark },
        )
        window.setBackgroundDrawable(ColorDrawable(colors.background.toArgb()))
    }
}
