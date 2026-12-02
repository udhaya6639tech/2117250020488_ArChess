package com.archess.android.arcore;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import com.google.ar.core.ArCoreApk;
import com.google.ar.core.ArCoreApk.Availability;

/**
 * Safely checks whether Google ARCore and Google Play Services for AR are supported
 * on the current device before entering AR Floor Chess mode.
 */
public final class ArCoreAvailabilityHelper {

    public enum Status {
        SUPPORTED_INSTALLED,
        SUPPORTED_NEEDS_INSTALL_OR_UPDATE,
        UNSUPPORTED
    }

    public interface Callback {
        void onResult(Status status, String detailMessage);
    }

    private ArCoreAvailabilityHelper() {
    }

    public static void checkSupport(Context context, Callback callback) {
        if (context == null || callback == null) {
            return;
        }
        checkInternal(context.getApplicationContext(), callback, 0);
    }

    private static void checkInternal(Context appContext, Callback callback, int attempt) {
        Availability availability;
        try {
            availability = ArCoreApk.getInstance().checkAvailability(appContext);
        } catch (Throwable ex) {
            callback.onResult(
                    Status.UNSUPPORTED,
                    "Google ARCore is not available on this device (" + ex.getMessage() + ")."
            );
            return;
        }

        if (availability.isTransient() && attempt < 8) {
            new Handler(Looper.getMainLooper()).postDelayed(
                    () -> checkInternal(appContext, callback, attempt + 1), 180L);
            return;
        }

        switch (availability) {
            case SUPPORTED_INSTALLED ->
                    callback.onResult(Status.SUPPORTED_INSTALLED, "Google ARCore ready.");
            case SUPPORTED_NOT_INSTALLED ->
                    callback.onResult(Status.SUPPORTED_NEEDS_INSTALL_OR_UPDATE,
                            "Google Play Services for AR needs to be installed to run AR Floor Chess.");
            case SUPPORTED_APK_TOO_OLD ->
                    callback.onResult(Status.SUPPORTED_NEEDS_INSTALL_OR_UPDATE,
                            "Google Play Services for AR needs to be updated to run AR Floor Chess.");
            default ->
                    callback.onResult(Status.UNSUPPORTED,
                            "This device does not support Google ARCore (" + availability.name()
                                    + "). Normal 3D Chess remains fully playable.");
        }
    }
}
