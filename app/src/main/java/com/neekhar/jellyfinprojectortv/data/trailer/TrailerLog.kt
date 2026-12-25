package com.neekhar.jellyfinprojectortv.data.trailer

import android.util.Log

/**
 * Structured trailer/preview logging (`adb logcat -s JptvTrailer`).
 * Guarded so plain JVM unit tests (where `android.util.Log` is not mocked) never crash.
 */
internal object TrailerLog {
    const val TAG = "JptvTrailer"

    fun d(message: String) {
        try {
            Log.d(TAG, message)
        } catch (_: RuntimeException) {
            // android.util.Log stub in JVM unit tests
        }
    }

    fun w(message: String, error: Throwable? = null) {
        try {
            if (error != null) Log.w(TAG, message, error) else Log.w(TAG, message)
        } catch (_: RuntimeException) {
            // android.util.Log stub in JVM unit tests
        }
    }
}
