package io.freemytv.lite;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;

import io.freemytv.Device;
import io.freemytv.HomeView;
import io.freemytv.Ui;

/** TVos Lite's home screen. */
public final class HomeActivity extends Activity {
    private HomeView home;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Ui.init(this);
        Device.offerAsHome(this);
        home = new HomeView(this);
        setContentView(home);
    }

    @Override protected void onResume() {
        super.onResume();
        home.resume();
        HomeButton.handOver(home);   // we were shown as an overlay meanwhile: carry on from there
        HomeButton.start(this);      // in case Fire OS stopped the Home button listener
    }

    @Override protected void onPause() {
        home.pause();
        super.onPause();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        home.reset();
    }

    @Override protected void onDestroy() {
        home.destroy();
        super.onDestroy();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        return home.onKey(event) || super.dispatchKeyEvent(event);
    }
}
