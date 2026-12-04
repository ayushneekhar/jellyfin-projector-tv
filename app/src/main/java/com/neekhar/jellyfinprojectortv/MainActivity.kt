package com.neekhar.jellyfinprojectortv

import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.neekhar.jellyfinprojectortv.core.theme.JellyfinTvTheme
import com.neekhar.jellyfinprojectortv.core.ui.IdleStage
import com.neekhar.jellyfinprojectortv.ui.JellyfinTvRoot

class MainActivity : ComponentActivity() {
    private var swallowedWakeKeyCode: Int? = null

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

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val tracker = (application as JellyfinTvApp).container.idleTracker
        if (event.action == KeyEvent.ACTION_DOWN && tracker.stage.value != IdleStage.ACTIVE) {
            swallowedWakeKeyCode = event.keyCode
            tracker.recordUserActivity()
            return true
        }
        if (event.action == KeyEvent.ACTION_UP && swallowedWakeKeyCode == event.keyCode) {
            swallowedWakeKeyCode = null
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            swallowedWakeKeyCode = null
        }
        tracker.recordUserActivity()
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val tracker = (application as JellyfinTvApp).container.idleTracker
        if (ev.action == MotionEvent.ACTION_DOWN && tracker.stage.value != IdleStage.ACTIVE) {
            tracker.recordUserActivity()
            return true
        }
        tracker.recordUserActivity()
        return super.dispatchTouchEvent(ev)
    }

    override fun onDestroy() {
        if (isFinishing) {
            val container = (application as JellyfinTvApp).container
            container.syncPlayManager.leaveGroup(disconnectSocket = true, showLeaveToast = false)
        }
        super.onDestroy()
    }
}
