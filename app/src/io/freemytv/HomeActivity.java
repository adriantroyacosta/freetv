package io.freemytv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.TextView;

/**
 * The home screen (Android's "Home" role in TVos mode). It runs in the :home process: if it crashes,
 * the safety net in the main process keeps working. On the 3rd crash within 5 min, the Watchdog gives the home screen
 * back to the TV's original one.
 */
public class HomeActivity extends Activity {
    private HomeView home;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Watchdog.install(this);
        if (Watchdog.crashedTooOften(this)) {
            // Don't try to draw again: only show a notice while the main process restores the original home screen.
            HomeMode.requestRevertHome(this);
            TextView t = new TextView(this);
            t.setText(Ui.tr("O Início do TVos teve um problema.\nVoltando para o Início original da TV…",
                    "The TVos home screen ran into a problem.\nGoing back to the TV's original home screen…")
                    + "\n\n" + Ui.tr("OK para tentar de novo. Voltar abre as configurações da TV.",
                    "Press OK to retry or Back to open TV settings.",
                    "Pulsa OK para reintentar o Atrás para abrir los ajustes de la TV."));
            t.setTextColor(Color.WHITE);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
            t.setGravity(Gravity.CENTER);
            t.setBackgroundColor(Color.rgb(7, 11, 30));
            setContentView(t);
            return;
        }
        Ui.init(this);
        home = new HomeView(this);
        setContentView(home);
        getWindow().setBackgroundDrawable(null);
    }

    @Override protected void onResume() {
        super.onResume();
        if (home != null) home.resume();
    }

    @Override protected void onPause() {
        if (home != null) home.pause();
        super.onPause();
    }

    /** Home button pressed on the home screen: back to the entry state (focus on the first app, sheet closed). */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (home != null) home.reset();
    }

    @Override protected void onStop() {
        super.onStop();
        // Never reuse the emergency screen after a successful recovery and a new activation.
        if (home == null) finish();
    }

    @Override protected void onDestroy() {
        if (home != null) home.destroy();
        super.onDestroy();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (home == null) {
            int key = event.getKeyCode();
            boolean retry = key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER;
            if (retry || key == KeyEvent.KEYCODE_BACK) {
                if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                    if (retry) HomeMode.requestRevertHome(this);
                    else {
                        try {
                            startActivity(new Intent(Settings.ACTION_SETTINGS));
                        } catch (android.content.ActivityNotFoundException | SecurityException e) {
                            AppLog.w("TV settings unavailable: " + e);
                        }
                    }
                }
                return true;
            }
        } else if (home.onKey(event)) return true;
        return super.dispatchKeyEvent(event);
    }
}
