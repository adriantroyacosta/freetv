package io.freemytv;

import android.content.Context;
import android.os.Build;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Original ⇄ TVos. "free": our home screen and screensaver, and the apps in the lists below turned off
 * (pm disable-user: still installed, back with one button). "original": everything as it came from the factory.
 *
 * It all goes through the TV's own ADB (Adb, 127.0.0.1:5555), which you allow once on the TV. The switches run as
 * background jobs (ModeJob) in the main process; the settings screen (the :home process) asks for them and follows the
 * state file. Only the TV itself asks for switches: nothing here listens to the network.
 */
final class HomeMode {
    private HomeMode() {}

    static final String PKG = "io.freemytv";
    static final String HOME_ACTIVITY = PKG + "/" + PKG + ".HomeActivity";
    static final String SETTINGS_ACTIVITY = PKG + "/" + PKG + ".SettingsActivity";
    static final String DREAM = PKG + "/" + PKG + ".Screensaver";
    static final String FREE = "free", ORIGINAL = "original";

    /** Google TV's home screen: the fallback when the TV's own one wasn't recorded. */
    static final String GOOGLE_HOME = "com.google.android.apps.tv.launcherx/.home.HomeActivity";
    /** Google TV has a RecoveryActivity that would take over the home screen without its launcher. */
    static final String GOOGLE_SETUP = "com.google.android.tungsten.setupwraith";

    /**
     * Turned off in TVos mode, when the TV has them. Google extras first, then TV-maker extras (TCL here; add
     * your brand's, see the README). The TV's own home screen and screensaver are added at switch time.
     */
    static final String[] DEBLOAT = {
        "com.google.android.play.games", "com.google.android.youtube.tvmusic",        // Play Games, YouTube Music
        // Sony Bravia
        "com.sony.dtv.promos", "com.sony.dtv.sonytab", "com.sonypicturescore",        // Sony promos, Sony tab, Bravia Core
        "com.vewd.core.integration.dia", "com.sony.dtv.b2b.vendorprotocol", "com.sony.dtv.b2b.softap",
        // TCL
        "com.tcl.magiconnectfree", "com.tcl.miracast",                                // screen mirroring apps
        "com.tcl.waterfall.overseas", "com.tcl.channelplus",                          // TCL Channel and its Live TV
        "com.tcl.messagebox", "com.tcl.usercenter",                                   // TCL messages and account
        "com.tcl.exhibit", "com.tcl.esticker", "com.tcl.hotelmenu",                   // store demo, hotel menu
        "com.tcl.repairguide", "com.tcl.ocean.instructions", "com.tcl.logkit",        // repair guide, manual, logs
    };

    /** The voice assistant, only with disable_assistant=true in config.properties (the mic button stops working). */
    static final String[] ASSISTANT = {"com.google.android.katniss", "com.android.hotwordenrollment.okgoogle"};

    /** Never turned off, not even by mistake (picture, sound, inputs, remote, store). Checked before every disable. */
    private static final Set<String> PROTECTED = new HashSet<>(Arrays.asList(
        "com.tcl.ttvs", "com.tvos", "com.tcl.systemserver", "com.tcl.systemui.plugin", "com.tcl.tv", "com.tcl.tvinput",
        "com.tcl.hearaid", "com.dolby.android.audio.service", "com.tcl.globalkeyoverlay", "com.tcl.autopair",
        "com.tcl.UpdatePeripheral", "com.tcl.dashboard", "com.tcl.suspension", "com.tcl.providers.config",
        "com.tcl.gamebar", "com.tcl.airplay2", "com.mirakulo.astrotv.service", "com.tcl.initsetup",
        "com.tcl.useragreement", "com.tcl.factory.view", "com.tcl.guard", "com.tcl.t_solo",
        "com.google.android.gms", "com.google.android.gsf", "com.android.vending", "com.google.android.apps.mediashell",
        "com.google.android.tv.remote.service", "com.google.android.inputmethod.latin", "com.google.android.webview",
        "com.android.tv.settings", "com.android.systemui", "android", PKG));

    /** One switch at a time (jobs can overlap: a boot check and a button press). */
    private static final Object RUN = new Object();
    private static final Object FILE_LOCK = new Object();

    // MARK: - Requests (from any process)

    /** Asks the main process to switch (the settings screen calls this). */
    static void request(Context c, String mode) {
        ModeJob.schedule(c, ModeJob.APPLY, mode, 0);
    }

    /** Our home screen crashed 3 times in 5 minutes: give the home screen back to the TV's own (asked by :home). */
    static void requestRevertHome(Context c) {
        ModeJob.schedule(c, ModeJob.REVERT, null, 0);
    }

    /** After the TV boots (and after a TV update): wait for the system to settle and check TVos mode. */
    static void bootCheck(Context c) {
        ModeJob.schedule(c, ModeJob.VERIFY, null, 45_000);
    }

    /** After an update of this app: complete TVos mode if anything is missing. */
    static void verify(Context c) {
        ModeJob.schedule(c, ModeJob.VERIFY, null, 0);
    }

    // MARK: - Switches (main process, from ModeJob)

    static void applyNow(Context c, String mode) {
        synchronized (RUN) {
            JSONObject state = state(c);
            if (ORIGINAL.equals(mode) && needsRestore(state)) {
                applyOriginal(c, true);
            } else if (FREE.equals(mode) && !needsRestore(state)) {
                applyFree(c);
            }
        }
    }

    static boolean needsRestore(JSONObject s) {
        return FREE.equals(s.optString("mode")) || ModePlan.needsRestore(s.optBoolean("pendingRestore"),
                s.optBoolean("homeReverted"), s.optJSONArray("disabled") == null ? 0 : s.optJSONArray("disabled").length());
    }

    private static void applyFree(Context c) {
        JSONObject s = state(c);
        try (Adb adb = connect(c, s)) {
            String found = currentHome(adb);
            if (found == null) throw new IOException(Ui.tr("Início atual desconhecido", "Unknown current home screen",
                    "No se pudo identificar el inicio actual"));
            String home = realHome(found);
            String dream = defaultDream(adb);
            String components = ModePlan.readDream(adb::shell);
            JSONObject latest = state(c);
            latest.put("originalHome", home).put("originalDream", dream).put("originalComponents", components);
            saveRequired(c, latest);
            JSONObject origMetrics = metrics(latest, ORIGINAL);
            if ((origMetrics == null || !origMetrics.has("homeMs") || !origMetrics.has("memAvailableMB") || !origMetrics.has("homePssMB")) && !home.isEmpty()) {
                busy(c, Ui.tr("Medindo o Início original…", "Measuring the original home screen…"));
                try {
                    measureHomeTime(c, adb, ORIGINAL);
                    measureMemory(c, adb, ORIGINAL);
                } catch (Exception e) {
                    AppLog.w("original measurement failed: " + e);
                }
            }
            busy(c, Ui.tr("Trocando o Início e a tela de descanso…", "Switching the home screen and screensaver…"));
            Set<String> enabled = packages(adb, "-e");
            if (!enabled.contains(packageOf(home))) throw new IOException("Original home unavailable");
            Set<String> plan = ModePlan.select(targets(home, dream), enabled, PROTECTED);
            // Commit the recovery plan before the first system change, including a reboot mid-command.
            s = state(c);
            s.put("pendingRestore", true).put("disabled", new JSONArray(sorted(plan)));
            saveRequired(c, s);
            setHome(adb);
            ModePlan.setDream(adb::shell, DREAM);
            Set<String> disabled = new HashSet<>();
            int done = 0;
            for (String pkg : plan) {
                busy(c, Ui.tr("Desligando apps (", "Turning off apps (") + ++done + "/" + plan.size() + ")…");
                if (adb.shell("pm disable-user --user 0 " + pkg).contains("disabled-user")) disabled.add(pkg);
                else AppLog.w("could not turn off " + pkg);
            }
            Watchdog.clear(c);
            s = state(c);
            s.put("mode", FREE).put("since", System.currentTimeMillis()).put("homeReverted", false)
                    .put("disabled", new JSONArray(sorted(disabled)));
            s.remove("pendingRestore");
            saveRequired(c, s);
            notice(c, Ui.tr("TVos ligado: Início e tela de descanso novos, " + disabled.size() + " apps desligados.",
                    "TVos is on: new home screen and screensaver, " + disabled.size() + " apps turned off.",
                    "TVos activado: nueva pantalla de inicio y protector de pantalla, " + disabled.size() + " apps desactivadas."));
            finishSwitch(c, adb, FREE);
        } catch (Exception e) {
            if (state(c).optBoolean("pendingRestore")) {
                applyOriginal(c, false);
                if (state(c).optBoolean("pendingRestore")) return;
            }
            done(c, Ui.tr("Não deu para ligar o TVos: ", "Couldn't turn on TVos: ") + e.getMessage());
        }
    }

    private static void setHome(Adb adb) throws IOException {
        check(adb.shell("cmd package set-home-activity " + HOME_ACTIVITY), "Success",
                Ui.tr("o Android não aceitou o novo Início", "Android didn't accept the new home screen"));
    }

    private static void finishSwitch(Context c, Adb adb, String mode) {
        try {
            busy(c, FREE.equals(mode) ? Ui.tr("Medindo o TVos…", "Measuring TVos…")
                    : Ui.tr("Medindo o Início original…", "Measuring the original home screen…"));
            measureHomeTime(c, adb, mode);
            measureMemory(c, adb, mode);
        } catch (Exception e) {
            AppLog.w("measurement failed: " + e);
        }
        done(c, null);
        try {
            adb.shell("am start -a android.intent.action.MAIN -c android.intent.category.HOME");
            ModeJob.schedule(c, ModeJob.MEMORY, mode, 120_000);
        } catch (Exception e) {
            AppLog.w("could not open home: " + e);
        }
    }

    private static void applyOriginal(Context c, boolean manual) {
        JSONObject s = state(c);
        try {
            s.put("pendingRestore", true);
            saveRequired(c, s);
            try (Adb adb = connect(c, s)) {
                busy(c, Ui.tr("Religando os apps…", "Turning the apps back on…"));
                String home = originalHome(s);
                List<String> failed = ModePlan.restoreApps(adb::shell, stringList(s, "disabled"), packages(adb, "-d"));
                busy(c, Ui.tr("Devolvendo o Início original…", "Restoring the original home screen…"));
                boolean homeOk = restoreHome(adb, home);
                ModePlan.setDream(adb::shell, s.optString("originalComponents", "null"));
                s = state(c);
                s.put("disabled", new JSONArray(failed));
                if (!failed.isEmpty() || !homeOk) {
                    saveRequired(c, s);
                    if (!homeOk) failed.add(Ui.tr("o Início original", "the original home screen"));
                    throw new IOException(String.join(", ", failed));
                }
                s.put("mode", ORIGINAL).put("since", System.currentTimeMillis()).put("homeReverted", false);
                s.remove("pendingRestore");
                saveRequired(c, s);
                notice(c, Ui.tr("Modo original: Início, tela de descanso e apps de fábrica de volta.",
                        "Original mode: the factory home screen, screensaver and apps are back."));
                if (manual) {
                    finishSwitch(c, adb, ORIGINAL);
                } else {
                    // Do not relaunch Settings for measurements during crash recovery.
                    done(c, null);
                    try {
                        adb.shell("am start -a android.intent.action.MAIN -c android.intent.category.HOME");
                    } catch (IOException e) {
                        AppLog.w("could not open restored home: " + e);
                    }
                }
            }
        } catch (Exception e) {
            done(c, Ui.tr("Não deu para voltar ao original: ", "Couldn't go back to the original: ") + e.getMessage());
        }
    }

    /** The recorded home screen; without one, Google TV's; without that, the system picks (we leave the role). */
    private static boolean restoreHome(Adb adb, String home) throws IOException {
        if (home.isEmpty() && adb.shell("pm path " + packageOf(GOOGLE_HOME)).contains("package:")) home = GOOGLE_HOME;
        if (!home.isEmpty()) {
            return adb.shell("cmd package set-home-activity '" + home.replace("'", "'\\''") + "'").contains("Success");
        }
        adb.shell("cmd role remove-role-holder --user 0 android.app.role.HOME " + PKG);
        return !homeHolder(adb).contains(PKG);
    }

    /** A crash recovery must restore the whole snapshot before reporting Original. */
    static void revertHomeNow(Context app) {
        synchronized (RUN) {
            if (needsRestore(state(app))) applyOriginal(app, false);
        }
    }

    /** Under RUN, a persisted progress message can only belong to an interrupted job. */
    static void recoverNow(Context app) {
        synchronized (RUN) {
            JSONObject s = state(app);
            if (s.optString("busy").isEmpty()) return;
            if (s.optBoolean("pendingRestore") || s.optBoolean("homeReverted")) applyOriginal(app, false);
            else done(app, null);
        }
    }

    /**
     * In TVos mode, checks that everything is still as we left it (the listed apps off, our home screen and
     * screensaver) and completes whatever is missing, with a notice. Runs after the TV boots (TV updates can turn
     * things back on) and after an update of this app.
     */
    static void verifyNow(Context app) {
        synchronized (RUN) {
            JSONObject s = state(app);
            if (s.optBoolean("pendingRestore") || s.optBoolean("homeReverted")
                    || (needsRestore(s) && !FREE.equals(s.optString("mode")))) {
                applyOriginal(app, false);
                return;
            }
            if (!s.optString("busy").isEmpty()) {
                done(app, null);
                s = state(app);
            }
            String fingerprint = Build.FINGERPRINT;
            boolean updated = !fingerprint.equals(s.optString("fingerprint", fingerprint));
            try {
                s.put("fingerprint", fingerprint);
                save(app, s);
            } catch (JSONException ignored) {}
            if (!FREE.equals(s.optString("mode"))) return;
            List<String> fixed = new ArrayList<>();
            try (Adb adb = Adb.connect(app, 10_000, null)) {
                if (!PKG.equals(homeHolder(adb))) {
                    setHome(adb);
                    fixed.add(Ui.tr("o Início", "the home screen"));
                }
                if (!DREAM.equals(ModePlan.readDream(adb::shell))) {
                    ModePlan.setDream(adb::shell, DREAM);
                    fixed.add(Ui.tr("a tela de descanso", "the screensaver"));
                }
                // Verification may only touch packages recorded by this activation.
                for (String pkg : ModePlan.select(stringList(s, "disabled"), packages(adb, "-e"), PROTECTED)) {
                    if (adb.shell("pm disable-user --user 0 " + pkg).contains("disabled-user")) fixed.add(pkg);
                }
            } catch (Exception e) {
                notice(app, Ui.tr("Não consegui conferir o TVos: ", "Couldn't check TVos: ") + e.getMessage());
                return;
            }
            if (!fixed.isEmpty()) {
                notice(app, (updated ? Ui.tr("A atualização da TV religou ", "The TV update turned back on ")
                        : Ui.tr("Desliguei o que faltava: ", "Turned off what was missing: ")) + String.join(", ", fixed) + ".");
            } else if (updated) {
                notice(app, Ui.tr("A TV foi atualizada; o TVos continua igual.", "The TV was updated; TVos is still on."));
            }
        }
    }

    /** What to turn off: the TV's own home screen and screensaver, Google TV's recovery home, and the lists above. */
    private static List<String> targets(String home, String dream) {
        List<String> out = new ArrayList<>();
        String homePkg = packageOf(home);
        if (homePkg != null && !homePkg.equals(PKG)) out.add(homePkg);
        out.add(GOOGLE_SETUP);
        String dreamPkg = packageOf(dream);
        if (dreamPkg != null && !dreamPkg.equals(PKG) && !dreamPkg.equals(homePkg)) out.add(dreamPkg);
        out.addAll(Arrays.asList(DEBLOAT));
        if (Config.DISABLE_ASSISTANT) out.addAll(Arrays.asList(ASSISTANT));
        return out;
    }

    /** The home screen in use now ("package/activity"): the HOME role holder, among the TV's home screens. */
    private static String currentHome(Adb adb) throws IOException {
        String holder = homeHolder(adb);
        if (holder.isEmpty() || holder.equals(PKG)) return null;
        String list = adb.shell("cmd package query-activities --brief --user 0 -a android.intent.action.MAIN"
                + " -c android.intent.category.HOME");
        for (String line : list.split("\n")) {
            line = line.trim();
            if (line.startsWith(holder + "/")) return line;
        }
        return null;
    }

    /**
     * The package that is the home screen now, or "". Some Android 12 TVs have no `cmd role get-role-holders` (it
     * answers "Unknown command"), so then we ask which activity opens HOME.
     */
    private static String homeHolder(Adb adb) throws IOException {
        String holder = adb.shell("cmd role get-role-holders --user 0 android.app.role.HOME").trim();
        if (holder.matches("[\\w.]+(;[\\w.]+)*")) return holder;
        String[] lines = adb.shell("cmd package resolve-activity --brief --user 0 -a android.intent.action.MAIN"
                + " -c android.intent.category.HOME").trim().split("\n");
        String component = lines[lines.length - 1].trim();
        // With no default home yet, the system's chooser answers ("android/...ResolverActivity"): unknown.
        return component.contains("/") && !component.startsWith("android/") ? packageOf(component) : "";
    }

    /** The recorded home screen of the TV, as {@link #realHome}. */
    private static String originalHome(JSONObject s) {
        return realHome(s.optString("originalHome", ""));
    }

    /**
     * Some TVs (TCL, Android 14) leave the HOME role with Google TV's recovery home, while launcherx is the one that
     * answers the Home button. Treat that as launcherx, or it stays on and "original" restores the recovery screen.
     */
    private static String realHome(String home) {
        return home.startsWith(GOOGLE_SETUP + "/") ? GOOGLE_HOME : home;
    }

    /** The system's default screensaver ("package/service"), or "". */
    private static String defaultDream(Adb adb) throws IOException {
        String d = adb.shell("settings get secure screensaver_default_component").trim();
        return d.contains("/") && !d.startsWith(PKG + "/") ? d : "";
    }

    private static String packageOf(String component) {
        if (component == null || component.isEmpty()) return null;
        int slash = component.indexOf('/');
        return slash > 0 ? component.substring(0, slash) : component;
    }

    /** Packages the shell sees (all; "-d" = only the disabled ones). The app alone can't see the ones it doesn't declare. */
    private static Set<String> packages(Adb adb, String flags) throws IOException {
        Set<String> out = new HashSet<>();
        for (String line : adb.shell("pm list packages --user 0 " + flags).split("\n")) {
            line = line.trim();
            if (line.isEmpty()) continue;
            if (!line.startsWith("package:")) throw new IOException("Invalid package list");
            out.add(line.substring(8));
        }
        if (out.isEmpty() && !"-d".equals(flags)) throw new IOException("Package list unavailable");
        return out;
    }

    private static Adb connect(Context c, JSONObject s) throws IOException {
        busy(c, Ui.tr("Conectando…", "Connecting…"));
        Adb adb = Adb.connect(c, 120_000, () -> busy(c, Ui.tr("Aceite o aviso “Permitir depuração” na TV (marque “Sempre permitir”).",
                "Accept “Allow USB debugging?” on the TV (tick “Always allow”).")));
        if (!s.optBoolean("adbAuthorized")) {
            JSONObject latest = state(c);
            try { latest.put("adbAuthorized", true); } catch (JSONException ignored) {}
            save(c, latest);
        }
        return adb;
    }

    private static void check(String output, String expected, String error) throws IOException {
        if (!output.contains(expected)) throw new IOException(error + " (" + output.trim() + ")");
    }

    // MARK: - Measurements (without opening apps: memory and the home button)

    private static void measureHomeTime(Context c, Adb adb, String mode) throws IOException, JSONException {
        List<Integer> samples = new ArrayList<>();
        Pattern total = Pattern.compile("TotalTime: (\\d+)");
        for (int i = 0; i < 3; i++) {
            adb.shell("am start -W -n " + SETTINGS_ACTIVITY);
            SystemClock.sleep(500);
            Matcher m = total.matcher(adb.shell("am start -W -a android.intent.action.MAIN -c android.intent.category.HOME"));
            if (m.find()) samples.add(Integer.parseInt(m.group(1)));
            SystemClock.sleep(600);
        }
        adb.shell("am start -W -n " + SETTINGS_ACTIVITY);
        if (samples.isEmpty()) return;
        Collections.sort(samples);
        putMetric(c, mode, "homeMs", samples.get(samples.size() / 2));
    }

    /** Two minutes after a switch (the home screen settled, caches trimmed). */
    static void measureMemoryNow(Context c, String mode) {
        synchronized (RUN) {
            if (!mode.equals(state(c).optString("mode"))) return;
            try (Adb adb = Adb.connect(c, 10_000, null)) {
                measureMemory(c, adb, mode);
            } catch (Exception e) {
                AppLog.w("memory measurement failed: " + e.getMessage());
            }
        }
    }

    private static void measureMemory(Context c, Adb adb, String mode) throws IOException, JSONException {
        Matcher avail = Pattern.compile("MemAvailable:\\s+(\\d+) kB").matcher(adb.shell("cat /proc/meminfo"));
        if (avail.find()) putMetric(c, mode, "memAvailableMB", Long.parseLong(avail.group(1)) / 1024);
        long pss = 0;
        String home = packageOf(originalHome(state(c)));
        String[] processes = FREE.equals(mode) ? new String[] {PKG + ":home"}
                : home == null ? new String[0] : new String[] {home, home + ":coreservices"};
        Pattern total = Pattern.compile("TOTAL PSS:\\s+(\\d+)");
        for (String p : processes) {
            Matcher m = total.matcher(adb.shell("dumpsys meminfo " + p));
            if (m.find()) pss += Long.parseLong(m.group(1));
        }
        if (pss > 0) putMetric(c, mode, "homePssMB", pss / 1024);
    }

    private static void putMetric(Context c, String mode, String key, long value) throws JSONException {
        JSONObject s = state(c);
        JSONObject metrics = s.optJSONObject("measured");
        if (metrics == null) metrics = new JSONObject();
        JSONObject m = metrics.optJSONObject(mode);
        if (m == null) m = new JSONObject();
        m.put(key, value).put("at", System.currentTimeMillis());
        metrics.put(mode, m);
        s.put("measured", metrics);
        save(c, s);
    }

    private static JSONObject metrics(JSONObject s, String mode) {
        JSONObject metrics = s.optJSONObject("measured");
        return metrics == null ? null : metrics.optJSONObject(mode);
    }

    // MARK: - State (a file shared by the two processes; atomic writes)

    static JSONObject state(Context c) {
        synchronized (FILE_LOCK) {
            File f = new File(c.getFilesDir(), "home-state.json");
            JSONObject s = null;
            if (f.exists()) {
                try (FileInputStream in = new FileInputStream(f)) {
                    byte[] data = new byte[(int) f.length()];
                    int read = 0;
                    while (read < data.length) {
                        int n = in.read(data, read, data.length - read);
                        if (n < 0) break;
                        read += n;
                    }
                    s = new JSONObject(new String(data, 0, read, StandardCharsets.UTF_8));
                } catch (IOException | JSONException ignored) {}
            }
            if (s == null) {
                s = defaults();
                syncLocal(c, s);
            }
            // "metrics" (before "measured") could hold made-up numbers: drop them, the next switch measures again.
            s.remove("metrics");
            return s;
        }
    }

    /**
     * Self-heals the state if the app's data was lost while it was already the TV's home screen. Measurements are
     * never filled in here: the comparison shows only what measureHomeTime and measureMemory really measured.
     */
    private static void syncLocal(Context c, JSONObject s) {
        try {
            android.content.Intent homeIntent = new android.content.Intent(android.content.Intent.ACTION_MAIN)
                    .addCategory(android.content.Intent.CATEGORY_HOME);
            android.content.pm.ResolveInfo ri = c.getPackageManager().resolveActivity(homeIntent, 0);
            boolean isHomeNow = ri != null && ri.activityInfo != null && PKG.equals(ri.activityInfo.packageName);
            if (isHomeNow && !FREE.equals(s.optString("mode")) && s.optString("busy").isEmpty()) {
                s.put("mode", FREE).put("homeReverted", false);
                // With no snapshot, restoreHome checks whether the Google launcher exists.
                if (s.optJSONArray("notices") == null) {
                    JSONArray notices = new JSONArray();
                    notices.put(new JSONObject().put("at", System.currentTimeMillis())
                            .put("text", Ui.tr("TVos ativo: Início e tela de descanso configurados.",
                                    "TVos active: home screen and screensaver configured.",
                                    "TVos activo: pantalla de inicio y protector configurados.")));
                    s.put("notices", notices);
                }
            }
        } catch (Exception ignored) {}
    }

    private static JSONObject defaults() {
        try {
            return new JSONObject().put("mode", ORIGINAL);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private static void saveRequired(Context c, JSONObject s) throws IOException {
        if (!save(c, s)) throw new IOException("Could not save recovery state");
    }

    private static boolean save(Context c, JSONObject s) {
        synchronized (FILE_LOCK) {
            File dir = c.getFilesDir();
            File tmp = new File(dir, "home-state.json.tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(s.toString().getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
            } catch (IOException e) {
                AppLog.w("could not save the state: " + e.getMessage());
                return false;
            }
            if (tmp.renameTo(new File(dir, "home-state.json"))) return true;
            AppLog.w("could not replace the state file");
            return false;
        }
    }

    private static void busy(Context c, String text) {
        JSONObject s = state(c);
        try { s.put("busy", text).put("error", ""); } catch (JSONException ignored) {}
        save(c, s);
    }

    private static void done(Context c, String error) {
        JSONObject s = state(c);
        s.remove("busy");
        try { s.put("error", error == null ? "" : error); } catch (JSONException ignored) {}
        save(c, s);
        if (error != null) {
            AppLog.w(error);
            notice(c, error);
        }
    }

    /** A notice for the settings screen. Keeps the last 20. */
    static void notice(Context c, String text) {
        AppLog.w("notice: " + text);
        JSONObject s = state(c);
        JSONArray old = s.optJSONArray("notices");
        JSONArray list = new JSONArray();
        try {
            list.put(new JSONObject().put("at", System.currentTimeMillis()).put("text", text));
            if (old != null) for (int i = 0; i < old.length() && list.length() < 20; i++) list.put(old.get(i));
            s.put("notices", list);
        } catch (JSONException ignored) {}
        save(c, s);
    }

    // MARK: - Helpers

    static List<String> stringList(JSONObject s, String key) {
        List<String> out = new ArrayList<>();
        JSONArray a = s.optJSONArray(key);
        if (a != null) for (int i = 0; i < a.length(); i++) out.add(a.optString(i));
        return out;
    }

    private static List<String> sorted(Set<String> set) {
        List<String> list = new ArrayList<>(set);
        Collections.sort(list);
        return list;
    }
}
