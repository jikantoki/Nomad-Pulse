package xyz.enoki.nomadpulse;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.core.content.ContextCompat;

public final class PermissionUtils {
    // Private constructor to prevent instantiation
    private PermissionUtils() {
        throw new AssertionError("PermissionUtils is a utility class and should not be instantiated");
    }

    /**
     * Check if the app has location permissions (FINE or COARSE)
     * <p>
     * This method checks if the app has been granted either ACCESS_FINE_LOCATION or
     * ACCESS_COARSE_LOCATION permission. At least one of these permissions is required
     * to start location-based services.
     * </p>
     * @param context The context to check permissions with. Must not be null.
     * @return true if at least one of FINE or COARSE location permission is granted,
     *         false if context is null or if no location permissions are granted
     */
    public static boolean hasLocationPermissions(Context context) {
        // Validate context parameter
        // Returning false instead of throwing exception to ensure safe failure
        // (service won't start without valid context)
        if (context == null) {
            return false;
        }

        // Check for basic location permissions (FINE or COARSE)
        boolean hasFineLocation = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED;

        boolean hasCoarseLocation = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED;

        // At least one of FINE or COARSE location permission is required
        return hasFineLocation || hasCoarseLocation;
    }

    /**
     * バックグラウンドで位置情報を使う権限（「常に許可」）があるか
     * <p>
     * 端末起動時やタスクキル後など、アプリが画面に出ていない状態から
     * 位置情報のフォアグラウンドサービスを起動するために必要。
     * Android 9以前にはこの権限がないため、通常の位置情報権限があれば true を返す。
     * </p>
     * @param context The context to check permissions with. Must not be null.
     * @return true if background location access is allowed
     */
    public static boolean hasBackgroundLocationPermission(Context context) {
        if (!hasLocationPermissions(context)) {
            return false;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return true;
        }
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION
        ) == PackageManager.PERMISSION_GRANTED;
    }
}
