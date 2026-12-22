package io.tvos;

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
        "com.tcl.tv",                           // live TV: it has its corner button
        "com.google.android.tv",                // live TV: it has its corner button
        "com.mediatek.wwtv.tvcenter",           // live TV: it has its corner button
        "com.sony.dtv.tvx",                     // live TV: it has its corner button
        "com.google.android.play.games",        // Google Play Games
        "com.tcl.t_solo",                       // TCL: T-Solo
        "com.tcl.waterfall.overseas",           // TCL Channel
        "com.tcl.dashboard",                    // TCL Home
        "com.tcl.ocean.instructions",           // TCL: User Guide
        "com.tcl.guard",                        // TCL: Safety Guard
        "com.tcl.exhibit",                      // TCL: T-Exhibition
    };

    static List<HomeApps.Item> cornerButtons() {
        return Arrays.asList(
                HomeApps.shortcut(HomeApps.LIVE_TV, Ui.tr("TV aberta", "Live TV", "TV en vivo"), "live_tv"),
                HomeApps.shortcut(HomeApps.INPUTS, Ui.tr("Entradas HDMI", "HDMI Inputs", "Entradas HDMI"), "hdmi"),
                HomeApps.shortcut(HomeApps.ANDROID_SETTINGS, Ui.tr("Ajustes da TV", "TV Settings", "Ajustes de la TV"), "tv_settings"));
    }

    /** The start of the bottom row. */
    static List<HomeApps.Item> inputs(Context c) {
        return TvInputs.inputs(c);
    }

    static void watchInputs(Context c, Runnable changed) {
        TvInputs.watch(c, changed);
    }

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
    static Intent intent(Context c, HomeApps.Item it) {
        switch (it.kind) {
            case HomeApps.LIVE_TV: return TvInputs.liveTv(c);
            case HomeApps.INPUT: return TvInputs.open(it);
            case HomeApps.SETTINGS: return new Intent(c, SettingsActivity.class);
            default: return null;
        }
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
            for (ResolveInfo ri : c.getPackageManager().queryIntentActivities(tvApps, 0)) {
                String pkg = ri.activityInfo.packageName;
                if (ModePlan.isPackage(pkg)) packages.add(pkg);
            }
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
