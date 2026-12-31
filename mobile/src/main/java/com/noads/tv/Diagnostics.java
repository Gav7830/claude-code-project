package com.noads.tv;

import android.content.Context;
import android.util.Log;

/** What the shared classes expect from the TV app's diagnostics. The phone app only uses Android's log. */
final class Diagnostics {
    private Diagnostics() {}

    static void init(Context context) {}

    static void log(String line) {
        Log.w("GClaudeTube", line);
    }
}
