package local.boox.review;

import android.app.Application;
import android.content.Context;
import android.os.Build;
import android.util.Log;
import org.lsposed.hiddenapibypass.HiddenApiBypass;

/** Lifts Android's hidden-API check before the BOOX Pen SDK reflects into android.onyx.*. */
public final class ReviewApp extends Application {
    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || !"ONYX".equalsIgnoreCase(Build.MANUFACTURER)) return;
        try {
            Log.i("BooxInk", "Hidden API exemption " + (HiddenApiBypass.addHiddenApiExemptions("") ? "applied" : "refused"));
        } catch (RuntimeException | LinkageError error) {
            Log.w("BooxInk", "Hidden API exemption failed", error);
        }
    }
}
