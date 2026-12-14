package tv.dumbtv.home.glass;

import android.app.Application;

/**
 * The one thing that has to run before anything else in this process: the crash handler.
 *
 * It covers the home screen, Options, the input screen and the accessibility Guard, because
 * they all live in this process. Nothing else belongs here — the app has no global state and
 * no startup work, which is what keeps a cold start fast.
 */
public final class HomeApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Crash.install(this);
    }
}
