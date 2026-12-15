package io.freemytv;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.View;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What shows up on the home screen and in "All Apps", and how to open each thing. Apps are 16:9 cards with their own TV
 * art (the Android TV "banner"), or their icon on a dark card. What changes between TVos and TVos Lite is in Device.
 */
final class HomeApps {
    private HomeApps() {}

    static final int APP = 0, LIVE_TV = 1, INPUT = 2, ALL_APPS = 3, SETTINGS = 4, ANDROID_SETTINGS = 5;
    /** The "HDMI Inputs" button: goes to the inputs in the bottom row (HomeView handles it). */
    static final int INPUTS = 6;
    /** TVos Lite: forget the order chosen on the TV (HomeView handles it), and the device's own home screen. */
    static final int RESTORE = 7, SYSTEM_HOME = 8;

    private static final int TILE_W = Device.TILE_W, TILE_H = TILE_W * 9 / 16;

    static final class Item {
        int kind;
        String label, pkg, inputId, number;
        String symbol;          // icon for the shortcuts
        volatile Bitmap tile;   // 16:9 card (apps)
        boolean connected = true;
    }

    /** Live TV apps of some brands (the antenna's channels open through the standard Android request first). */
    private static final String[] LIVE_TV_APPS = {"com.tcl.tv", "com.google.android.tv", "com.mediatek.wwtv.tvcenter", "com.sony.dtv.tvx"};

    private static final Map<String, Bitmap> TILES = new HashMap<>();   // package → ready card

    /** The home screen's apps. */
    static List<Item> shelf(Context c) {
        List<Item> items = new ArrayList<>();
        PackageManager pm = c.getPackageManager();
        for (String pkg : shelfPackages(c)) {
            if (items.size() >= Config.SHELF_MAX) break;
            if (launchIntent(pm, pkg) == null) continue;
            Item it = app(pkg, shelfLabel(pm, pkg));
            it.tile = tile(c, pkg);
            items.add(it);
        }
        return items;
    }

    /** The order chosen on the TV (the apps' menu); without one, shelf_apps in config.properties, or else Device.SHELF. */
    private static List<String> shelfPackages(Context c) {
        String saved = prefs(c).getString(SHELF_KEY, null);
        if (saved != null) return ShelfOrder.decode(saved);   // may be empty: every app was removed
        return configuredShelf();
    }

    private static List<String> configuredShelf() {
        List<String> out = ShelfOrder.decode(Config.SHELF_APPS);
        if (out.isEmpty()) for (String[] d : Device.SHELF) out.add(d[1]);
        return out;
    }

    private static final String SHELF_KEY = "shelf";

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("home-ui", Context.MODE_PRIVATE);
    }

    /**
     * The order to edit: without the installed apps past SHELF_MAX, or removing an app would bring another one in. Apps
     * that aren't installed right now (one being updated, say) keep their place.
     */
    private static List<String> editableShelf(Context c) {
        PackageManager pm = c.getPackageManager();
        List<String> out = new ArrayList<>();
        int installed = 0;
        for (String pkg : shelfPackages(c)) {
            if (launchIntent(pm, pkg) != null && ++installed > Config.SHELF_MAX) continue;
            out.add(pkg);
        }
        return out;
    }

    private static void store(Context c, List<String> order) {
        prefs(c).edit().putString(SHELF_KEY, ShelfOrder.encode(order)).apply();
    }

    /** Keeps the order the apps were left in. */
    static void saveShelf(Context c, List<Item> visible) {
        List<String> packages = new ArrayList<>();
        for (Item it : visible) packages.add(it.pkg);
        store(c, ShelfOrder.arrange(editableShelf(c), packages));
    }

    static void removeFromShelf(Context c, String pkg) {
        store(c, ShelfOrder.remove(editableShelf(c), pkg));
    }

    /** False when the shelf is full. */
    static boolean addToShelf(Context c, String pkg) {
        List<String> order = editableShelf(c);
        PackageManager pm = c.getPackageManager();
        int shown = 0;
        for (String p : order) if (!p.equals(pkg) && launchIntent(pm, p) != null) shown++;
        if (shown >= Config.SHELF_MAX) return false;
        store(c, ShelfOrder.add(order, pkg));
        return true;
    }

    /** Back to the apps in config.properties. */
    static void resetShelf(Context c) {
        prefs(c).edit().remove(SHELF_KEY).apply();
    }

    /** Only apps the person installed: never the TV's own ones, nor this one. */
    static boolean canUninstall(Context c, String pkg) {
        if (pkg == null || pkg.equals(c.getPackageName())) return false;
        try {
            return (c.getPackageManager().getApplicationInfo(pkg, 0).flags & ApplicationInfo.FLAG_SYSTEM) == 0;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** Opens Android's own confirmation; false if the app can't be uninstalled or the TV has no such screen. */
    static boolean uninstall(Context c, String pkg) {
        if (!canUninstall(c, pkg)) return false;
        Intent confirm = new Intent(Intent.ACTION_DELETE, Uri.fromParts("package", pkg, null));
        if (!(c instanceof Activity)) confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(confirm);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            AppLog.w("couldn't uninstall " + pkg + ": " + e.getMessage());
            return false;
        }
    }

    /** The short name in Device.SHELF, or else the app's own. */
    private static String shelfLabel(PackageManager pm, String pkg) {
        for (String[] d : Device.SHELF) if (d[1].equals(pkg)) return d[0];
        return label(pm, pkg);
    }

    private static String label(PackageManager pm, String pkg) {
        try {
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    static Item shortcut(int kind, String label, String symbol) {
        Item it = new Item();
        it.kind = kind;
        it.label = label;
        it.symbol = symbol;
        return it;
    }

    private static Item app(String pkg, String label) {
        Item it = new Item();
        it.kind = APP;
        it.pkg = pkg;
        it.label = label;
        return it;
    }

    /**
     * Every HDMI input (the ones with no device on are shown dimmed). A name you gave the input in the TV's settings is
     * used as the label, and input_names in config.properties wins over it.
     */
    static List<Item> inputs(Context c) {
        List<Item> out = new ArrayList<>();
        TvInputManager tim = (TvInputManager) c.getSystemService(Context.TV_INPUT_SERVICE);
        if (tim == null) return out;
        List<TvInputInfo> list = new ArrayList<>();
        try {
            for (TvInputInfo info : tim.getTvInputList()) {
                if (info.getType() == TvInputInfo.TYPE_HDMI && info.getParentId() == null) list.add(info);
            }
        } catch (RuntimeException e) {
            return out;
        }
        Collections.sort(list, (a, b) -> a.getId().compareTo(b.getId()));
        Pattern digit = Pattern.compile("(\\d)");
        for (int i = 0; i < list.size(); i++) {
            TvInputInfo info = list.get(i);
            int number = i + 1;
            Matcher m = digit.matcher(String.valueOf(info.loadLabel(c)));
            if (m.find()) number = Integer.parseInt(m.group(1));
            // TCL TVs report "connected standby" for every port, with or without a device; only truly "connected"
            // (a device that is on and sending a signal) counts.
            int state = TvInputManager.INPUT_STATE_DISCONNECTED;
            try {
                state = tim.getInputState(info.getId());
            } catch (RuntimeException ignored) {
            }
            CharSequence custom = null;
            if (Build.VERSION.SDK_INT >= 24) {
                try {
                    custom = info.loadCustomLabel(c);
                } catch (RuntimeException ignored) {
                }
            }
            String label = custom != null && custom.length() > 0 ? custom.toString() : "HDMI " + number;
            String own = inputName(number);
            if (own != null) label = own;
            Item it = shortcut(INPUT, label, "hdmi");
            it.inputId = info.getId();
            it.number = String.valueOf(number);
            it.connected = state == TvInputManager.INPUT_STATE_CONNECTED;
            out.add(it);
        }
        Collections.sort(out, (a, b) -> a.number.compareTo(b.number));
        return out;
    }

    /** input_names in config.properties ("1:Nintendo,3:PS5"): your name for HDMI `number`, or null. */
    private static String inputName(int number) {
        for (String pair : Config.INPUT_NAMES.split(",")) {
            int colon = pair.indexOf(':');
            if (colon <= 0) continue;
            if (pair.substring(0, colon).trim().equals(String.valueOf(number))) {
                String name = pair.substring(colon + 1).trim();
                return name.isEmpty() ? null : name;
            }
        }
        return null;
    }

    /**
     * Installed, enabled apps that are not on the home screen (the TV's Settings is among them), without their cards:
     * loadTile adds them.
     */
    static List<Item> others(Context c) {
        PackageManager pm = c.getPackageManager();
        // Only what is really on the shelf: the apps past SHELF_MAX stay here.
        Set<String> onShelf = new HashSet<>();
        for (String pkg : shelfPackages(c)) {
            if (onShelf.size() < Config.SHELF_MAX && launchIntent(pm, pkg) != null) onShelf.add(pkg);
        }
        Set<String> seen = new HashSet<>(onShelf);
        seen.addAll(Arrays.asList(LIVE_TV_APPS));
        seen.addAll(Arrays.asList(Device.HIDDEN));
        seen.add(c.getPackageName());
        List<Item> items = new ArrayList<>();
        for (String category : Device.APP_CATEGORIES) {
            for (ResolveInfo ri : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(category), 0)) {
                String pkg = ri.activityInfo.packageName;
                if (seen.add(pkg)) items.add(app(pkg, String.valueOf(ri.loadLabel(pm))));
            }
        }
        // Configured for the shelf and removed from it: listed even if hidden or not made for TVs, or it'd be nowhere.
        Set<String> listed = new HashSet<>(onShelf);
        for (Item it : items) listed.add(it.pkg);
        listed.add(c.getPackageName());
        for (String pkg : configuredShelf()) {
            if (launchIntent(pm, pkg) != null && listed.add(pkg)) items.add(app(pkg, label(pm, pkg)));
        }
        Collections.sort(items, (a, b) -> a.label.toLowerCase(Locale.ROOT).compareTo(b.label.toLowerCase(Locale.ROOT)));
        items.addAll(Device.lastInAllApps());
        return items;
    }

    static void loadTile(Context c, Item it) {
        it.tile = it.kind == APP ? tile(c, it.pkg) : symbolTile(c, it.symbol);
    }

    /** Frees the cards of the apps that aren't in `keep`. */
    static synchronized void forgetTiles(List<Item> keep) {
        Set<String> packages = new HashSet<>();
        for (Item it : keep) packages.add(it.pkg);
        TILES.keySet().retainAll(packages);
    }

    /** Opens the item with the system zoom transition growing out of the card (the app starts opening right away). */
    static boolean open(Context c, Item it, View from, RectF at) {
        Intent intent;
        switch (it.kind) {
            case APP:
                intent = launchIntent(c.getPackageManager(), it.pkg);
                if (intent != null) intent.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                break;
            case LIVE_TV:
                intent = liveTv(c);
                break;
            case INPUT:
                intent = new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(it.inputId));
                break;
            case ANDROID_SETTINGS:
                intent = new Intent(Settings.ACTION_SETTINGS);
                break;
            default:
                intent = Device.intent(c, it.kind);
        }
        if (intent == null) return false;
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(intent, ActivityOptions.makeScaleUpAnimation(from, (int) at.left, (int) at.top,
                    Math.max((int) at.width(), 1), Math.max((int) at.height(), 1)).toBundle());
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            AppLog.w("couldn't open " + it.label + ": " + e.getMessage());
            return false;
        }
    }

    /**
     * Live TV: the antenna input's channels through the standard Android request (opening the TV app by itself may go
     * back to the last input used, like an HDMI); otherwise a known live TV app. Null = this TV has none.
     */
    static Intent liveTv(Context c) {
        PackageManager pm = c.getPackageManager();
        String tuner = tunerInput(c);
        if (tuner != null) {
            Intent channels = new Intent(Intent.ACTION_VIEW, TvContract.buildChannelsUriForInput(tuner));
            if (channels.resolveActivity(pm) != null) return channels;
        }
        for (String pkg : LIVE_TV_APPS) {
            Intent app = launchIntent(pm, pkg);
            if (app != null) return app;
        }
        return null;
    }

    /**
     * The TV's antenna (tuner) input, or null. The TV maker's hardware tuner comes first: system apps also declare
     * tuner inputs (TCL: AirPlay), and Android names the hardware ones "…/HW<id>".
     */
    private static String tunerInput(Context c) {
        TvInputManager tim = (TvInputManager) c.getSystemService(Context.TV_INPUT_SERVICE);
        if (tim == null) return null;
        String system = null, fallback = null;
        try {
            for (TvInputInfo info : tim.getTvInputList()) {
                if (info.getType() != TvInputInfo.TYPE_TUNER || info.isPassthroughInput()) continue;
                if (info.getServiceInfo() != null && info.getServiceInfo().applicationInfo != null
                        && (info.getServiceInfo().applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0) {
                    if (info.getId().contains("/HW")) return info.getId();
                    if (system == null) system = info.getId();
                }
                if (fallback == null) fallback = info.getId();
            }
        } catch (RuntimeException ignored) {
        }
        return system != null ? system : fallback;
    }

    private static Intent launchIntent(PackageManager pm, String pkg) {
        Intent intent = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (intent == null) intent = pm.getLaunchIntentForPackage(pkg);
        return intent != null ? intent : Device.launchIntent(pm, pkg);
    }

    // MARK: - Cards

    private static synchronized Bitmap tile(Context c, String pkg) {
        Bitmap tile = TILES.get(pkg);
        if (tile != null) return tile;
        tile = bannerTile(c, pkg);
        if (tile == null) tile = iconTile(c, pkg);
        tile.setHasMipMap(true);
        TILES.put(pkg, tile);
        return tile;
    }

    /** The app's official TV art (the Android TV banner), at the highest density the app has. */
    private static Bitmap bannerTile(Context c, String pkg) {
        PackageManager pm = c.getPackageManager();
        Drawable d = null;
        try {
            Intent launch = launchIntent(pm, pkg);
            if (launch != null && launch.getComponent() != null) {
                ActivityInfo ai = pm.getActivityInfo(launch.getComponent(), 0);
                int res = ai.getBannerResource();
                if (res != 0) d = pm.getResourcesForApplication(ai.applicationInfo).getDrawableForDensity(res, DisplayMetrics.DENSITY_XXXHIGH, null);
            }
            if (d == null) d = pm.getApplicationBanner(pkg);
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
        }
        if (d == null) return null;
        Bitmap b = Bitmap.createBitmap(TILE_W, TILE_H, Device.TILE_FORMAT);
        Canvas canvas = new Canvas(b);
        canvas.drawColor(0xFF15161C);   // banners with transparency sit on a dark background
        d.setBounds(0, 0, TILE_W, TILE_H);
        d.draw(canvas);
        return b;
    }

    /** No banner: the app's icon (in its proper shape, with some margin) on a dark card. */
    private static Bitmap iconTile(Context c, String pkg) {
        Bitmap b = darkTile();
        Canvas canvas = new Canvas(b);
        Drawable icon = null;
        try {
            PackageManager pm = c.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            if (ai.icon != 0) {
                try {
                    icon = pm.getResourcesForApplication(ai).getDrawableForDensity(ai.icon, DisplayMetrics.DENSITY_XXXHIGH, null);
                } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
                }
            }
            if (icon == null) icon = pm.getApplicationIcon(ai);
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        if (icon == null) return b;
        if (Build.VERSION.SDK_INT >= 26 && icon instanceof AdaptiveIconDrawable) {
            drawAdaptive(canvas, (AdaptiveIconDrawable) icon);
        } else {
            // Legacy icon (a free-form drawing with transparency): smaller, no frame.
            int s = Math.round(TILE_H * 0.46f);
            icon.setBounds((TILE_W - s) / 2, (TILE_H - s) / 2, (TILE_W + s) / 2, (TILE_H + s) / 2);
            icon.draw(canvas);
        }
        return b;
    }

    /** Adaptive icon: the layers clipped to a squircle, like an Apple icon. */
    private static void drawAdaptive(Canvas canvas, AdaptiveIconDrawable icon) {
        int size = Math.round(TILE_H * 0.56f), pad = size / 4;
        float left = (TILE_W - size) / 2f, top = (TILE_H - size) / 2f;
        Path clip = new Path();
        clip.addRoundRect(new RectF(left, top, left + size, top + size), size * 0.2237f, size * 0.2237f, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clip);
        for (Drawable layer : new Drawable[] {icon.getBackground(), icon.getForeground()}) {
            if (layer == null) continue;
            layer.setBounds(Math.round(left) - pad, Math.round(top) - pad, Math.round(left) + size + pad, Math.round(top) + size + pad);
            layer.draw(canvas);
        }
        canvas.restore();
    }

    /** Our settings: the icon in white on a dark card. */
    private static Bitmap symbolTile(Context c, String symbol) {
        Bitmap b = darkTile();
        Symbols.draw(c, new Canvas(b), symbol, TILE_W / 2f, TILE_H / 2f, TILE_H * 0.36f, 0xF2FFFFFF);
        b.setHasMipMap(true);
        return b;
    }

    private static Bitmap darkTile() {
        Bitmap b = Bitmap.createBitmap(TILE_W, TILE_H, Device.TILE_FORMAT);
        Paint bg = new Paint();
        bg.setShader(new LinearGradient(0, 0, 0, TILE_H, 0xFF2B2E3A, 0xFF17191F, Shader.TileMode.CLAMP));
        new Canvas(b).drawRect(0, 0, TILE_W, TILE_H, bg);
        return b;
    }
}
