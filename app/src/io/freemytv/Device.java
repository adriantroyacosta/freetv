package io.freemytv;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.os.SystemClock;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** What the shared home screen (core/) needs to know about TVos on Google TV. TVos Lite has its own Device. */
final class Device {
    private Device() {}

    /** Slow devices: no animations, names before pictures. */
    static final boolean LIGHT = false;
    static final int TILE_W = 384;
    static final Bitmap.Config TILE_FORMAT = Bitmap.Config.ARGB_8888;
    static final String[] APP_CATEGORIES = {Intent.CATEGORY_LEANBACK_LAUNCHER};

    /** The home screen's apps without shelf_apps in config.properties, in this order, when installed: name, package. */
    static final String[][] SHELF = {
        {"Netflix", "com.netflix.ninja"},
        {"YouTube", "com.google.android.youtube.tv"},
        {"Prime Video", "com.amazon.amazonvideo.livingroom"},
        {"Disney+", "com.disney.disneyplus"},
        {"Max", "com.wbd.stream"},
        {"Apple TV", "com.apple.atve.androidtv.appletv"},
        {"Apple TV", "com.apple.atve.sony.appletv"},      // Sony's build
        {"Hulu", "com.hulu.livingroomplus"},
        {"Paramount+", "com.cbs.ott"},
        {"Paramount+", "com.cbs.ca"},                     // outside the US
        {"Peacock", "com.peacocktv.peacockandroid"},
        {"Globoplay", "com.globo.globotv"},
        {"Spotify", "com.spotify.tv.android"},
    };

    /** Kept out of "All Apps" (only hidden, still installed). Add the ones your TV shows that you never use. */
    static final String[] HIDDEN = {
        "com.google.android.play.games",        // Google Play Games
        "com.tcl.t_solo",                       // TCL: T-Solo
        "com.tcl.waterfall.overseas",           // TCL Channel
        "com.tcl.dashboard",                    // TCL Home
        "com.tcl.ocean.instructions",           // TCL: User Guide
        "com.tcl.guard",                        // TCL: Safety Guard
        "com.tcl.exhibit",                      // TCL: T-Exhibition
    };

    /** The end of the bottom row (TV Settings has its corner button). */
    static List<HomeApps.Item> shortcuts(Context c) {
        return Arrays.asList(
                HomeApps.shortcut(HomeApps.ALL_APPS, Ui.tr("Todos os Apps", "All Apps"), "apps"),
                HomeApps.shortcut(HomeApps.SETTINGS, Ui.tr("Ajustes do Início", "Home Settings"), "settings"));
    }

    static List<HomeApps.Item> lastInAllApps() {
        return Collections.singletonList(HomeApps.shortcut(HomeApps.SETTINGS, "TVos", "sparkles"));
    }

    /** What opens our own shortcuts; null = nothing. */
    static Intent intent(Context c, int kind) {
        return kind == HomeApps.SETTINGS ? new Intent(c, SettingsActivity.class) : null;
    }

    /** For apps without a launcher entry. */
    static Intent launchIntent(PackageManager pm, String pkg) {
        return null;
    }

    private static long freedAt;   // main thread

    /**
     * Back on the home screen: stops the TV apps left in the background (a streaming app keeps 80-150 MB), so the
     * next app finds that memory free; the price is that an app you've just left starts afresh. Android 12 on Sony
     * ignores ActivityManager.killBackgroundProcesses from apps, so this goes through our own ADB connection
     * (`am kill`, which only touches background processes). At most every 30 s: each run opens that connection.
     */
    static void freeMemory(Context context, String keep) {
        long now = SystemClock.elapsedRealtime();
        if (freedAt != 0 && now - freedAt < 30_000) return;
        freedAt = now;
        final Context c = context.getApplicationContext();
        new Thread(() -> {
            Set<String> packages = new LinkedHashSet<>();
            Intent tvApps = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
            for (ResolveInfo ri : c.getPackageManager().queryIntentActivities(tvApps, 0)) packages.add(ri.activityInfo.packageName);
            packages.remove(c.getPackageName());
            packages.remove(keep);
            if (packages.isEmpty()) return;
            try (Adb adb = Adb.connect(c, 0, null)) {   // 0: never wait for a permission prompt
                adb.shell("am kill " + String.join("; am kill ", packages));
            } catch (Exception e) {
                AppLog.w("couldn't free background apps: " + e.getMessage());
            }
        }, "free-memory").start();
    }
}
