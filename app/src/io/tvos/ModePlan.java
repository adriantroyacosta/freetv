package io.tvos;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Only packages enabled before this switch belong to its recovery plan. */
final class ModePlan {
    private ModePlan() {}

    static boolean isPackage(String pkg) {
        return pkg != null && pkg.matches("[a-zA-Z0-9_.]+");
    }

    static Set<String> select(Iterable<String> targets, Set<String> enabled, Set<String> protectedApps) {
        Set<String> plan = new LinkedHashSet<>();
        for (String pkg : targets) {
            if (isPackage(pkg) && enabled.contains(pkg) && !protectedApps.contains(pkg)) plan.add(pkg);
        }
        return plan;
    }

    static boolean needsRestore(boolean pending, boolean reverted, int remaining) {
        return pending || reverted || remaining > 0;
    }

    interface Shell {
        String run(String command) throws IOException;
    }

    static List<String> restoreApps(Shell shell, List<String> plan, Set<String> disabled) throws IOException {
        List<String> failed = new ArrayList<>();
        for (String pkg : plan) {
            if (!disabled.contains(pkg)) continue;
            if (!isPackage(pkg)) throw new IOException("Invalid package name");
            if (!shell.run("pm enable --user 0 " + pkg).contains("new state: enabled")) failed.add(pkg);
        }
        return failed;
    }

    static String readDream(Shell shell) throws IOException {
        String value = shell.run("settings get secure screensaver_components").trim();
        if ("null".equals(value) || value.isEmpty()) return value;
        for (String component : value.split(",", -1)) {
            if (!component.matches("[a-zA-Z0-9_.]+/[a-zA-Z0-9_.$]+")) {
                throw new IOException("Invalid screensaver setting");
            }
        }
        return value;
    }

    static void setDream(Shell shell, String value) throws IOException {
        if ("null".equals(value)) shell.run("settings delete secure screensaver_components");
        else shell.run("settings put secure screensaver_components '" + value.replace("'", "'\\''") + "'");
        if (!value.equals(readDream(shell))) throw new IOException("Could not set screensaver");
    }
}
