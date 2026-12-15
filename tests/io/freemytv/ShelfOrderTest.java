package io.freemytv;

import static io.freemytv.ShelfOrder.add;
import static io.freemytv.ShelfOrder.arrange;
import static io.freemytv.ShelfOrder.decode;
import static io.freemytv.ShelfOrder.encode;
import static io.freemytv.ShelfOrder.remove;
import static io.freemytv.ShelfOrder.target;

import java.util.Arrays;
import java.util.List;

/** Run with ./test.sh */
public final class ShelfOrderTest {
    public static void main(String[] args) {
        eq(arrange(list("a", "b", "c"), list("c", "a", "b")), list("c", "a", "b"));
        eq(arrange(list("a", "gone", "b"), list("b", "a")), list("b", "gone", "a"));   // not installed now: keeps its place
        eq(arrange(list("a", "b"), list("x", "b", "a")), list("b", "a"));   // x was just removed: it must not come back
        eq(remove(list("a", "b"), "a"), list("b"));
        eq(remove(list("a"), "a"), list());
        eq(add(list("a", "b"), "c"), list("a", "b", "c"));
        eq(add(list("a", "b"), "a"), list("b", "a"));
        eq(target(0, -1, 0, 5, 5), 0);
        eq(target(1, 1, 0, 5, 5), 2);
        eq(target(4, 1, 0, 5, 8), 4);    // stays within the row
        eq(target(4, 0, 1, 5, 8), 7);    // shorter second row: its last place
        eq(target(6, 0, -1, 5, 8), 1);
        eq(target(6, 0, 1, 5, 8), 6);
        eq(decode(encode(list("a", "b"))), list("a", "b"));
        eq(decode(""), list());
        System.out.println("OK");
    }

    private static List<String> list(String... s) {
        return Arrays.asList(s);
    }

    private static void eq(Object actual, Object expected) {
        if (!expected.equals(actual)) throw new AssertionError("expected " + expected + ", got " + actual);
    }
}
