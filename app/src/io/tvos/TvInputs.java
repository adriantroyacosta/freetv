package io.tvos;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What only a TV has: its HDMI inputs and live TV. Not in TVos Lite: sticks and boxes have neither. */
final class TvInputs {
    private TvInputs() {}

    /** Live TV apps of some brands (the antenna's channels open through the standard Android request first). */
    private static final String[] LIVE_TV_APPS = {"com.tcl.tv", "com.google.android.tv", "com.mediatek.wwtv.tvcenter", "com.sony.dtv.tvx"};

    private static TvInputManager.TvInputCallback watching;   // main thread

    /** Runs `changed` whenever an input comes, goes, or its device turns on or off; null = stop. */
    static void watch(Context c, final Runnable changed) {
        TvInputManager tim = (TvInputManager) c.getSystemService(Context.TV_INPUT_SERVICE);
        if (tim == null) return;
        if (watching != null) tim.unregisterCallback(watching);
        watching = changed == null ? null : new TvInputManager.TvInputCallback() {
            @Override public void onInputStateChanged(String inputId, int state) { changed.run(); }
            @Override public void onInputAdded(String inputId) { changed.run(); }
            @Override public void onInputRemoved(String inputId) { changed.run(); }
        };
        if (watching != null) tim.registerCallback(watching, new Handler(Looper.getMainLooper()));
    }

    static Intent open(HomeApps.Item input) {
        return new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(input.inputId));
    }

    /**
     * Every HDMI input (the ones with no device on are shown dimmed). A name you gave the input in the TV's settings is
     * used as the label, and input_names in config.properties wins over it.
     */
    static List<HomeApps.Item> inputs(Context c) {
        List<HomeApps.Item> out = new ArrayList<>();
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
        Pattern digit = Pattern.compile("(\\d+)");
        for (int i = 0; i < list.size(); i++) {
            TvInputInfo info = list.get(i);
            int number = i + 1;
            Matcher m = digit.matcher(String.valueOf(info.loadLabel(c)));
            if (m.find()) {
                try { number = Integer.parseInt(m.group(1)); } catch (NumberFormatException ignored) {}
            }
            // TCL TVs report "connected standby" for every port, with or without a device; only truly "connected"
            // (a device that is on and sending a signal) counts.
            int state = TvInputManager.INPUT_STATE_DISCONNECTED;
            try {
                state = tim.getInputState(info.getId());
            } catch (RuntimeException ignored) {
            }
            CharSequence custom = null;
            try {
                custom = info.loadCustomLabel(c);
            } catch (RuntimeException ignored) {
            }
            String label = custom != null && custom.length() > 0 ? custom.toString() : "HDMI " + number;
            String own = inputName(number);
            if (own != null) label = own;
            HomeApps.Item it = HomeApps.shortcut(HomeApps.INPUT, label, "hdmi");
            it.inputId = info.getId();
            it.number = String.valueOf(number);
            it.connected = state == TvInputManager.INPUT_STATE_CONNECTED;
            out.add(it);
        }
        Collections.sort(out, (a, b) -> Integer.compare(Integer.parseInt(a.number), Integer.parseInt(b.number)));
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
            Intent app = HomeApps.launchIntent(pm, pkg);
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
}
