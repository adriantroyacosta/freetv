package io.freemytv;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/**
 * The menu that opens when OK is held on an app: a dark panel under it (or above it, near the bottom of the screen).
 * It only draws and keeps the selection; MinimalView handles the keys and does what was chosen.
 */
final class AppMenu {
    static final int MOVE = 0, REMOVE = 1, UNINSTALL = 2, ADD = 3;
    private static final float WIDTH = 380, ROW = 74, PAD = 12, RADIUS = 22, GAP = 26, MARGIN = 80, BOTTOM = 1040;

    /** The app the menu is for. */
    HomeApps.Item item;
    final RectF panel = new RectF();
    private final RectF row = new RectF();
    private final Paint back = new Paint(Paint.ANTI_ALIAS_FLAG), focus = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Paint label, labelOn;
    private int[] actions = new int[0];
    private String[] labels = new String[0];
    private int index;
    private boolean open;
    private float k = 1, w, h;

    void setSize(int width, int height, float scale) {
        w = width;
        h = height;
        k = scale;
        label = Ui.text(Ui.medium, 28 * k, 0xFFE5E5EA);
        labelOn = Ui.text(Ui.semibold, 28 * k, 0xFF111216);
        back.setColor(0xFF2A2B31);
        focus.setColor(0xFFFFFFFF);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(Math.max(1, 1.5f * k));
        edge.setColor(0x24FFFFFF);
    }

    void open(HomeApps.Item app, int[] choices, RectF anchor) {
        item = app;
        actions = choices;
        labels = new String[choices.length];
        for (int i = 0; i < choices.length; i++) labels[i] = name(choices[i]);
        index = 0;
        float pw = WIDTH * k, ph = (choices.length * ROW + 2 * PAD) * k;
        float left = Math.max(MARGIN * k, Math.min(w - MARGIN * k - pw, anchor.centerX() - pw / 2));
        float top = anchor.bottom + GAP * k;
        if (top + ph > BOTTOM * k) top = anchor.top - GAP * k - ph;
        panel.set(left, top, left + pw, top + ph);
        open = true;
    }

    void close() {
        open = false;
    }

    boolean isOpen() {
        return open;
    }

    /** Returns true if the selection changed. */
    boolean move(int dy) {
        int next = Math.max(0, Math.min(actions.length - 1, index + dy));
        if (next == index) return false;
        index = next;
        return true;
    }

    int selected() {
        return actions[index];
    }

    void draw(Canvas c) {
        if (label == null || labels.length == 0) return;
        float r = RADIUS * k;
        c.drawRoundRect(panel, r, r, back);
        c.drawRoundRect(panel, r, r, edge);
        for (int i = 0; i < labels.length; i++) {
            float top = panel.top + (PAD + i * ROW) * k;
            row.set(panel.left + PAD * k, top, panel.right - PAD * k, top + ROW * k);
            Paint p = i == index ? labelOn : label;
            if (i == index) c.drawRoundRect(row, r - PAD * k, r - PAD * k, focus);
            c.drawText(labels[i], row.left + 24 * k, row.centerY() + Ui.halfCap(p), p);
        }
    }

    private static String name(int action) {
        switch (action) {
            case MOVE: return Ui.tr("Mover", "Move");
            case REMOVE: return Ui.tr("Remover do Início", "Remove from Home");
            case UNINSTALL: return Ui.tr("Desinstalar", "Uninstall");
            default: return Ui.tr("Adicionar ao Início", "Add to Home");
        }
    }
}
