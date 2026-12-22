package io.tvos;

import android.util.Log;

/** The app's log (adb logcat -s TVos). Never logs keys. */
final class AppLog {
    private AppLog() {}

    static void w(String message) {
        Log.i("TVos", message);
    }
}
