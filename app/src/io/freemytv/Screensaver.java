package io.freemytv;

import android.service.dreams.DreamService;

/**
 * The screensaver (turned on in TVos mode via `settings put secure screensaver_components`): ClockDream. The system
 * still decides when it starts and when the TV turns off. Any key exits.
 */
public class Screensaver extends DreamService {
    private ClockDream clock;

    @Override public void onAttachedToWindow() {
        super.onAttachedToWindow();
        Watchdog.install(this);
        Ui.init(this);
        setInteractive(false);
        setFullscreen(true);
        setScreenBright(true);
        clock = new ClockDream(this);
        setContentView(clock);
    }

    @Override public void onDreamingStarted() {
        super.onDreamingStarted();
        clock.start();
    }

    @Override public void onDreamingStopped() {
        if (clock != null) clock.stop();
        super.onDreamingStopped();
    }

    @Override public void onDetachedFromWindow() {
        if (clock != null) clock.stop();
        super.onDetachedFromWindow();
    }
}
