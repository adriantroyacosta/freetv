package io.freemytv;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;

import java.util.Calendar;

/**
 * The settings screen's background: a slow aurora in the colors of the hour (AGSL, Android 13+; a plain gradient on
 * Android 12). It's drawn into a ¼-scale layer, scaled up, and only redrawn when it moves (advance).
 */
final class Sky {
    // Background, middle and highlight for each phase of the day.
    private static final int[] NIGHT = {0x070B1E, 0x16225A, 0x4B2F8F};
    private static final int[] DAWN = {0x24183F, 0xE89A55, 0xF6D59A};
    private static final int[] DAY = {0x1E57C8, 0x4FB9EC, 0x9EE2EE};
    private static final int[] SUNSET = {0x2E1650, 0xE2546C, 0xF39A4F};
    private static final int[] DUSK = {0x10173A, 0x36348A, 0x8A4BB0};
    private static final int SUNRISE_AT = 5 * 60 + 30, SUNSET_AT = 17 * 60 + 40;   // minutes since midnight

    private static final String AURORA =
        "uniform float2 res;\n" +
        "uniform float2 layer;\n" +
        "uniform float t;\n" +               // seconds
        "uniform float dim;\n" +
        "uniform half3 c0;\n" +
        "uniform half3 c1;\n" +
        "uniform half3 c2;\n" +
        "float hash(float2 p) {\n" +
        "  p = fract(p * float2(123.34, 456.21));\n" +
        "  p += dot(p, p + 45.32);\n" +
        "  return fract(p.x * p.y);\n" +
        "}\n" +
        "float noise(float2 p) {\n" +
        "  float2 i = floor(p);\n" +
        "  float2 f = fract(p);\n" +
        "  float2 u = f * f * (3.0 - 2.0 * f);\n" +
        "  float a = hash(i);\n" +
        "  float b = hash(i + float2(1.0, 0.0));\n" +
        "  float c = hash(i + float2(0.0, 1.0));\n" +
        "  float d = hash(i + float2(1.0, 1.0));\n" +
        "  return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);\n" +
        "}\n" +
        "float fbm2(float2 p) {\n" +
        "  return 0.6 * noise(p) + 0.3 * noise(p * 2.03 + 17.0);\n" +
        "}\n" +
        "float fbm(float2 p) {\n" +
        "  float v = 0.5 * noise(p);\n" +
        "  p = p * 2.03 + 17.0;\n" +
        "  v += 0.25 * noise(p);\n" +
        "  p = p * 2.03 + 17.0;\n" +
        "  v += 0.125 * noise(p);\n" +
        "  p = p * 2.03 + 17.0;\n" +
        "  return v + 0.0625 * noise(p);\n" +
        "}\n" +
        // A slowly flowing domain warp; darker at the top and the bottom, so white text stands out.
        "half4 main(float2 xy) {\n" +
        "  float2 uv = xy / layer;\n" +
        "  float2 p = float2(uv.x * (res.x / res.y), uv.y) * 1.7;\n" +
        "  float tt = t * 0.0175;\n" +
        "  float2 q = float2(fbm2(p + float2(0.0, tt)), fbm2(p + float2(5.2, 1.3) - tt));\n" +
        "  float n = fbm(p + 2.0 * q + float2(1.7 + tt, 9.2));\n" +
        "  float band = smoothstep(0.02, 0.38, uv.y) * (1.0 - smoothstep(0.5, 0.92, uv.y));\n" +
        "  float curtain = smoothstep(0.35, 0.85, n) * (0.35 + 0.65 * band);\n" +
        "  half3 col = mix(c0, c1, smoothstep(0.15, 0.85, n));\n" +
        "  col = mix(col, c2, curtain * 0.85);\n" +
        "  float vig = 1.0 - 0.38 * smoothstep(0.35, 1.0, uv.y) - 0.2 * smoothstep(0.45, 0.95, abs(uv.x - 0.5) * 1.6);\n" +
        "  float scrim = 1.0 - 0.22 * (1.0 - smoothstep(0.0, 0.42, uv.y));\n" +
        // ±½ a color level of noise breaks up the banding of a dark gradient on a big screen.
        "  return half4(col * vig * scrim * (1.0 - dim) + (hash(xy) - 0.5) / 255.0, 1.0);\n" +
        "}\n";

    private final int[] colors = new int[3];
    private final Paint paint = new Paint(), fallback = new Paint();
    private final RenderNode node = new RenderNode("sky");
    private RuntimeShader aurora;
    private int w = 1, h = 1, lw = 1, lh = 1;
    private boolean dirty = true;

    Sky() {
        pickColors(System.currentTimeMillis());
        node.setUseCompositingLayer(true, null);
        try {
            aurora = new RuntimeShader(AURORA);
            paint.setShader(aurora);
            aurora.setFloatUniform("dim", dim());
            for (int i = 0; i < 3; i++) {
                aurora.setFloatUniform("c" + i, channel(colors[i], 16), channel(colors[i], 8), channel(colors[i], 0));
            }
        } catch (RuntimeException | LinkageError e) {   // Android 12: no AGSL
            aurora = null;
        }
    }

    void setSize(int width, int height) {
        w = Math.max(1, width);
        h = Math.max(1, height);
        lw = Math.max(1, Math.round(w / 4f));
        lh = Math.max(1, Math.round(h / 4f));
        node.setPosition(0, 0, lw, lh);
        fallback.setShader(new LinearGradient(0, 0, 0, h, 0xFF000000 | colors[1], 0xFF000000 | colors[0], Shader.TileMode.CLAMP));
        if (aurora == null) return;
        aurora.setFloatUniform("res", w, h);
        aurora.setFloatUniform("layer", lw, lh);
        dirty = true;
    }

    void advance(float seconds) {
        if (aurora == null) return;
        aurora.setFloatUniform("t", seconds);
        dirty = true;
    }

    void draw(Canvas c) {
        if (aurora == null) {
            c.drawRect(0, 0, w, h, fallback);
            return;
        }
        if (dirty) {
            RecordingCanvas rc = node.beginRecording(lw, lh);
            try {
                rc.drawPaint(paint);
            } finally {
                node.endRecording();
            }
            dirty = false;
        }
        c.save();
        c.scale((float) w / lw, (float) h / lh);
        c.drawRenderNode(node);
        c.restore();
    }

    /** Bright skies (day, dawn) are darkened a little more, so white text stays readable. */
    private float dim() {
        float brightest = 0;
        for (int c : colors) {
            brightest = Math.max(brightest, 0.2126f * channel(c, 16) + 0.7152f * channel(c, 8) + 0.0722f * channel(c, 0));
        }
        return 0.2f + Math.max(0, Math.min(0.22f, (brightest - 0.45f) * 0.5f));
    }

    private void pickColors(long now) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(now);
        float m = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE) + cal.get(Calendar.SECOND) / 60f;
        int[] at = {SUNRISE_AT - 60, SUNRISE_AT - 15, SUNRISE_AT + 45, SUNSET_AT - 45, SUNSET_AT, SUNSET_AT + 45, SUNSET_AT + 105};
        int[][] phase = {NIGHT, DAWN, DAY, DAY, SUNSET, DUSK, NIGHT};
        System.arraycopy(NIGHT, 0, colors, 0, 3);
        for (int i = 0; i < at.length - 1; i++) {
            if (m < at[i] || m >= at[i + 1]) continue;
            float f = (m - at[i]) / (at[i + 1] - at[i]);
            for (int k = 0; k < 3; k++) colors[k] = mix(phase[i][k], phase[i + 1][k], f);
        }
    }

    private static float channel(int rgb, int shift) {
        return ((rgb >> shift) & 255) / 255f;
    }

    private static int mix(int a, int b, float f) {
        int out = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            out |= Math.round(((a >> shift) & 255) * (1 - f) + ((b >> shift) & 255) * f) << shift;
        }
        return out;
    }
}
