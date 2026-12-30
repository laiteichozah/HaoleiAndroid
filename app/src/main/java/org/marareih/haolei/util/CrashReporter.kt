package org.marareih.haolei.util

import android.util.Log

object CrashReporter {
    fun log(message: String) {
        if (!org.marareih.haolei.BuildConfig.DEBUG) {
            // Local log only. Nothing is transmitted: the privacy statement in Settings says there is no crash reporting.
            Log.i("HaoleiCrashReporter", "LOG: $message")
        }
    }

    fun reportError(t: Throwable, message: String? = null) {
        if (!org.marareih.haolei.BuildConfig.DEBUG) {
            // Local log only (see above).
            Log.e("HaoleiCrashReporter", "ERROR: ${message ?: t.message}", t)
        } else {
            Log.e("HaoleiCrashReporter", "DEBUG ERROR: ${message ?: t.message}", t)
        }
    }
}
