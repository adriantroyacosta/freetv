package io.tvos;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

public final class ModePlanTest {
    public static void main(String[] args) throws IOException {
        Set<String> plan = ModePlan.select(Arrays.asList("home", "off", "system", "promo", "missing", "home"),
                Set.of("home", "system", "promo"), Set.of("system"));
        assert plan.equals(Set.of("home", "promo"));
        assert ModePlan.needsRestore(true, false, 0);
        assert ModePlan.needsRestore(false, true, 0);
        assert ModePlan.needsRestore(false, false, 1);
        assert !ModePlan.needsRestore(false, false, 0);

        // Power loss after only the first command. Leave previously disabled apps alone.
        List<String> commands = new ArrayList<>();
        List<String> failed = ModePlan.restoreApps(cmd -> {
            commands.add(cmd);
            return "new state: enabled";
        }, new ArrayList<>(plan), Set.of("home", "off"));
        assert commands.equals(List.of("pm enable --user 0 home"));
        assert failed.isEmpty();
        assert ModePlan.restoreApps(cmd -> "error", List.of("promo"), Set.of("promo")).equals(List.of("promo"));

        // An interrupted restore can run again from the saved plan without touching completed entries.
        try {
            ModePlan.restoreApps(cmd -> {
                if (cmd.endsWith("promo")) throw new IOException("Disconnected");
                return "new state: enabled";
            }, List.of("home", "promo"), Set.of("home", "promo"));
            throw new AssertionError("Unexpected restore success");
        } catch (IOException expected) {}
        commands.clear();
        failed = ModePlan.restoreApps(cmd -> {
            commands.add(cmd);
            return "new state: enabled";
        }, List.of("home", "promo"), Set.of("promo", "off"));
        assert commands.equals(List.of("pm enable --user 0 promo"));
        assert failed.isEmpty();

        for (String value : List.of("null", "", "tv/.Dream", "tv/.Dream,other/other.Clock$Night")) {
            List<String> log = new ArrayList<>();
            ModePlan.setDream(cmd -> {
                log.add(cmd);
                return value + "\r\n";
            }, value);
            assert log.get(0).equals(value.equals("null") ? "settings delete secure screensaver_components"
                    : "settings put secure screensaver_components '" + value + "'");
            assert log.get(1).equals("settings get secure screensaver_components");
        }
        try {
            ModePlan.setDream(cmd -> "other/.Dream", "tv/.Dream");
            throw new AssertionError("Unconfirmed screensaver change");
        } catch (IOException expected) {}
        try {
            ModePlan.readDream(cmd -> "Permission denied");
            throw new AssertionError("Invalid snapshot");
        } catch (IOException expected) {}
        assert ModePlan.isPackage("com.example.app_1");
        assert !ModePlan.isPackage(null);
        assert !ModePlan.isPackage("com.example;rm -rf /");
        assert ModePlan.select(List.of("com.bad;id", "promo"), Set.of("com.bad;id", "promo"), Set.of()).equals(Set.of("promo"));
        try {
            ModePlan.restoreApps(cmd -> "new state: enabled", List.of("com.bad;id"), Set.of("com.bad;id"));
            throw new AssertionError("Accepted invalid package name");
        } catch (IOException expected) {}
        System.out.println("ModePlan OK");
    }
}
