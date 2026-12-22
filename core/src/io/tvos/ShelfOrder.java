package io.tvos;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The order of the home screen's apps, as package names. Plain Java, so it can be tested without a TV (test.sh). */
final class ShelfOrder {
    private ShelfOrder() {}

    /** Deals `visible`, in its order, into the places those apps hold in `order`; the others stay where they are. */
    static List<String> arrange(List<String> order, List<String> visible) {
        List<String> dealt = new ArrayList<>(visible);
        dealt.retainAll(order);   // a screen not refreshed yet may still show an app that was just removed
        Set<String> moving = new HashSet<>(dealt);
        List<String> out = new ArrayList<>();
        int next = 0;
        for (String pkg : order) out.add(moving.contains(pkg) ? dealt.get(next++) : pkg);
        return out;
    }

    static List<String> remove(List<String> order, String pkg) {
        List<String> out = new ArrayList<>();
        for (String p : order) if (!p.equals(pkg)) out.add(p);
        return out;
    }

    /** At the end, and only once. */
    static List<String> add(List<String> order, String pkg) {
        List<String> out = remove(order, pkg);
        out.add(pkg);
        return out;
    }

    static String encode(List<String> order) {
        return String.join(",", order);
    }

    static List<String> decode(String s) {
        Set<String> seen = new java.util.LinkedHashSet<>();
        for (String p : s.split(",")) {
            String trimmed = p.trim();
            if (!trimmed.isEmpty()) seen.add(trimmed);
        }
        return new ArrayList<>(seen);
    }
}
