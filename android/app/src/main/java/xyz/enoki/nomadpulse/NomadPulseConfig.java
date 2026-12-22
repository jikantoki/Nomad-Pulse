package xyz.enoki.nomadpulse;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * ネイティブのバックグラウンドサービスが使う設定値
 * <p>
 * WebView（Vue）が生きていない状態（タスクキル後・端末起動直後）でも位置情報を送信できるように、
 * ログイン情報と位置情報共有の設定を SharedPreferences に保存しておく。
 * 値は Vue 側から {@link NomadPulseNativePlugin#syncConfig} 経由で同期される。
 * </p>
 */
public final class NomadPulseConfig {
    private static final String PREFS_NAME = "nomad_pulse_native_service";

    /** 位置情報を送信するAPIのURL（Vue側の CapacitorHttp.post と同じ） */
    public static final String DEFAULT_API_URL = "https://api-nomadpulse.enoki.xyz/updateGeoLocation.php";

    /** Cloudflare移行で使えなくなった旧APIホスト（保存済み設定の移行用） */
    private static final String LEGACY_API_HOST = "https://api.nomadpulse.enoki.xyz";
    private static final String CURRENT_API_HOST = "https://api-nomadpulse.enoki.xyz";

    public final boolean guest;
    public final String userId;
    public final String userToken;
    public final String apiId;
    public final String apiToken;
    public final String apiPassword;
    public final String apiUrl;

    /** スマートな位置情報取得（適応間隔・変化駆動・相乗り）を使うか。既定はスマート */
    public final boolean smartLocation;
    /** 共有の一時停止 */
    public final boolean pause;
    /** 時間制限 */
    public final boolean shareTimeEnabled;
    public final int shareTimeStartHour;
    public final int shareTimeStartMin;
    public final int shareTimeEndHour;
    public final int shareTimeEndMin;
    /** 場所制限 */
    public final boolean shareLocationEnabled;
    public final double shareLocationCenterLat;
    public final double shareLocationCenterLng;
    public final double shareLocationDistance;

    private NomadPulseConfig(SharedPreferences p) {
        guest = p.getBoolean("guest", true);
        userId = p.getString("userId", "");
        userToken = p.getString("userToken", "");
        apiId = p.getString("apiId", "");
        apiToken = p.getString("apiToken", "");
        apiPassword = p.getString("apiPassword", "");
        String storedApiUrl = p.getString("apiUrl", DEFAULT_API_URL);
        // 旧ホストで保存されたままの端末でも、Vue側の再同期を待たずに新ホストへ送る
        if (storedApiUrl != null && storedApiUrl.startsWith(LEGACY_API_HOST)) {
            storedApiUrl = CURRENT_API_HOST + storedApiUrl.substring(LEGACY_API_HOST.length());
        }
        apiUrl = storedApiUrl;

        smartLocation = p.getBoolean("smartLocation", true);
        pause = p.getBoolean("pause", false);
        shareTimeEnabled = p.getBoolean("shareTimeEnabled", false);
        shareTimeStartHour = p.getInt("shareTimeStartHour", 0);
        shareTimeStartMin = p.getInt("shareTimeStartMin", 0);
        shareTimeEndHour = p.getInt("shareTimeEndHour", 0);
        shareTimeEndMin = p.getInt("shareTimeEndMin", 0);
        shareLocationEnabled = p.getBoolean("shareLocationEnabled", false);
        shareLocationCenterLat = Double.longBitsToDouble(p.getLong("shareLocationCenterLat", Double.doubleToLongBits(0)));
        shareLocationCenterLng = Double.longBitsToDouble(p.getLong("shareLocationCenterLng", Double.doubleToLongBits(0)));
        shareLocationDistance = Double.longBitsToDouble(p.getLong("shareLocationDistance", Double.doubleToLongBits(0)));
    }

    public static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static NomadPulseConfig load(Context context) {
        return new NomadPulseConfig(prefs(context));
    }

    /** ログイン済みで、サーバーに送信できる資格情報が揃っているか */
    public boolean isLoggedIn() {
        return !guest
            && userId != null && !userId.isEmpty() && !"guest".equals(userId)
            && userToken != null && !userToken.isEmpty();
    }

    /** 位置情報共有の判定（Vue側 shouldShareLocation と同じロジック） */
    public boolean shouldShareLocation(double lat, double lng, int currentHour, int currentMin) {
        if (pause) {
            return false;
        }
        if (shareTimeEnabled && !isWithinTimeRange(currentHour, currentMin)) {
            return false;
        }
        if (shareLocationEnabled && !isWithinLocationRange(lat, lng)) {
            return false;
        }
        return true;
    }

    private boolean isWithinTimeRange(int currentHour, int currentMin) {
        int currentTime = currentHour * 60 + currentMin;
        int startTime = shareTimeStartHour * 60 + shareTimeStartMin;
        int endTime = shareTimeEndHour * 60 + shareTimeEndMin;
        if (startTime > endTime) {
            // 日をまたぐ場合（例: 22:00～6:00）
            return currentTime >= startTime || currentTime <= endTime;
        }
        return currentTime >= startTime && currentTime <= endTime;
    }

    private boolean isWithinLocationRange(double lat, double lng) {
        double centerLat = shareLocationCenterLat;
        double centerLng = shareLocationCenterLng;
        // 中心座標が設定されていない場合は範囲外とみなす
        if (centerLat == 0 && centerLng == 0) {
            return false;
        }
        double r = 6_371_000;
        double dLat = Math.toRadians(lat - centerLat);
        double dLng = Math.toRadians(lng - centerLng);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
            + Math.cos(Math.toRadians(centerLat)) * Math.cos(Math.toRadians(lat))
            * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return r * c <= shareLocationDistance;
    }
}
