package com.neekhar.jellyfinprojectortv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.neekhar.jellyfinprojectortv.core.theme.JellyfinTvTheme
import com.neekhar.jellyfinprojectortv.ui.JellyfinTvRoot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())

        val container = (application as JellyfinTvApp).container
        setContent {
            JellyfinTvTheme {
                JellyfinTvRoot(container = container)
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing) {
            val container = (application as JellyfinTvApp).container
            container.syncPlayManager.leaveGroup(disconnectSocket = true, showLeaveToast = false)
        }
        super.onDestroy()
    }
}
