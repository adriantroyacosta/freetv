package io.freemytv;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.os.Build;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** What the shared home screen (core/) needs to know about TVos Lite: Fire TV sticks and Android TV boxes. */
public final class Device {
    private Device() {}

    /** Slow devices: no animations, names before pictures. */
    static final boolean LIGHT = true;
    static final int TILE_W = 336;
    static final Bitmap.Config TILE_FORMAT = Bitmap.Config.RGB_565;
    /** TV apps first (they come with a banner), then phone-style apps. */
    static final String[] APP_CATEGORIES = {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER};

    private static final String AMAZON_HOME = "com.amazon.tv.launcher", PRIME_VIDEO = "com.amazon.firebat";

    /** The home screen's apps without lite_shelf_apps in config.properties, in this order, when installed: name, package. */
    static final String[][] SHELF = {
        {"Disney+", "com.disney.disneyplus"},
        {"Prime Video", PRIME_VIDEO},                              // Fire TV
        {"Prime Video", "com.amazon.amazonvideo.livingroom"},
        {"HBO Max", "com.hbo.hbonow"},                             // Fire TV
        {"HBO Max", "com.wbd.stream"},
        {"Netflix", "com.netflix.ninja"},
        {"Xuper", "com.xuper.netxxus"},
        {"YouTube", "com.amazon.firetv.youtube"},                  // Fire TV
        {"YouTube", "com.google.android.youtube.tv"},
        {"Apple TV", "com.apple.atve.amazon.appletv"},             // Fire TV
        {"Apple TV", "com.apple.atve.androidtv.appletv"},
    };

    /** Not apps you'd open: Amazon's own home pieces. */
    static final String[] HIDDEN = {AMAZON_HOME, "com.amazon.firehomestarter", "com.amazon.tv.website_launcher"};

    /**
     * Amazon's ad and telemetry apps. Fire OS 5.2.9 won't let adb turn them off, but any app may stop them while they
     * sit in the background, which gives their memory to the app you open next.
     */
    private static final String[] AMAZON_EXTRAS = {
        "com.amazon.kso.blackbird",            // home screen ads
        "com.amazon.ftvads.deeplinking",
        "com.amazon.shoptv.client",            // shopping
        "com.amazon.shoptv.firetv.client",
        "com.amazon.alexashopping",
        "com.amazon.kor.demo",                 // store demo mode
        "com.amazon.storm.lightning.tutorial",
        "com.amazon.gamehub",
        "com.amazon.client.metrics",           // telemetry
        "com.amazon.device.metrics",
        "com.amazon.tv.fw.metrics",
        "com.amazon.perfcollection",
        "com.amazon.logan",
        "com.amazon.ftv.screensaver",          // photo screensaver: >100 MB, kept around after it ends
        "com.amazon.ftv.profilepicker",
        "com.amazon.avod",                     // Prime Video's player
    };

    /** "Amazon Home" was chosen: HomeButton lets it stay until the next Home press. */
    public static volatile boolean amazonWanted;

    public static boolean isFireTv() {
        return "Amazon".equalsIgnoreCase(Build.MANUFACTURER);
    }

    /**
     * On a TV box any app can be the home screen: offers ours (pressing Home then asks which one to use). Not on Fire
     * TV, which only accepts Amazon's: HomeButton deals with that.
     */
    public static void offerAsHome(Context c) {
        if (isFireTv()) return;
        PackageManager pm = c.getPackageManager();
        ComponentName home = new ComponentName(c, "io.freemytv.lite.BoxHome");
        if (pm.getComponentEnabledSetting(home) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) return;
        pm.setComponentEnabledSetting(home, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
    }

    static List<HomeApps.Item> cornerButtons() {
        return Collections.singletonList(
                HomeApps.shortcut(HomeApps.ANDROID_SETTINGS, Ui.tr("Ajustes", "Settings", "Ajustes"), "settings"));
    }

    /** A stick or a box has no inputs of its own. */
    static List<HomeApps.Item> inputs(Context c) {
        return Collections.emptyList();
    }

    static void watchInputs(Context c, Runnable changed) {}

    /** The bottom row: All Apps, the way back to the first list, and the device's own home screen. */
    static List<HomeApps.Item> shortcuts(Context c) {
        List<HomeApps.Item> items = new ArrayList<>();
        items.add(HomeApps.shortcut(HomeApps.ALL_APPS, Ui.tr("Todos os Apps", "All Apps"), "apps"));
        items.add(HomeApps.shortcut(HomeApps.RESTORE, Ui.tr("Restaurar apps do Início", "Restore Home Apps"), "sync"));
        if (systemHome(c).resolveActivity(c.getPackageManager()) != null) {
            items.add(HomeApps.shortcut(HomeApps.SYSTEM_HOME, isFireTv()
                    ? Ui.tr("Início da Amazon", "Amazon Home", "Inicio de Amazon")
                    : Ui.tr("Escolher o Início", "Choose Home Screen", "Elegir inicio"), "home"));
        }
        return items;
    }

    static List<HomeApps.Item> lastInAllApps() {
        return Collections.emptyList();
    }

    /** What opens our own shortcuts (called when one is chosen); null = nothing. */
    static Intent intent(Context c, HomeApps.Item it) {
        if (it.kind != HomeApps.SYSTEM_HOME) return null;
        amazonWanted = isFireTv();
        return systemHome(c);
    }

    private static Intent systemHome(Context c) {
        if (!isFireTv()) return new Intent(Settings.ACTION_HOME_SETTINGS);
        Intent amazon = c.getPackageManager().getLaunchIntentForPackage(AMAZON_HOME);
        return amazon != null ? amazon
                : new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(AMAZON_HOME);
    }

    /** Some Fire TV apps (Prime Video) only have a plain MAIN activity, without a launcher entry. */
    static Intent launchIntent(PackageManager pm, String pkg) {
        if (!PRIME_VIDEO.equals(pkg)) return null;
        for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).setPackage(pkg), 0)) {
            if (r.activityInfo.exported) return new Intent(Intent.ACTION_MAIN).setClassName(pkg, r.activityInfo.name);
        }
        return null;
    }

    /**
     * Stops everything that sits in the background: Amazon's extras and every app you've left (keep: the one being
     * opened, or null on the home screen). On a 1 GB stick a streaming app that has to wait for memory is the one that
     * gets closed while loading; the price is that an app you've just left starts afresh. Only background processes:
     * Android never lets this touch what's on screen, nor persistent system services.
     */
    static void freeMemory(Context context, final String keep) {
        final Context c = context.getApplicationContext();
        new Thread(() -> {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            Set<String> stop = new HashSet<>(Arrays.asList(AMAZON_EXTRAS));
            stop.add(PRIME_VIDEO);
            for (String category : APP_CATEGORIES) {
                Intent apps = new Intent(Intent.ACTION_MAIN).addCategory(category);
                for (ResolveInfo r : c.getPackageManager().queryIntentActivities(apps, 0)) stop.add(r.activityInfo.packageName);
            }
            stop.remove(c.getPackageName());
            stop.remove(AMAZON_HOME);
            stop.remove(keep);
            if (PRIME_VIDEO.equals(keep)) stop.remove("com.amazon.avod");
            for (String pkg : stop) am.killBackgroundProcesses(pkg);
        }, "free-memory").start();
    }
}
