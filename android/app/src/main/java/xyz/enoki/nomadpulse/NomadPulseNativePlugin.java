package xyz.enoki.nomadpulse;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.location.Location;
import android.net.Uri;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.view.Window;
import androidx.activity.result.ActivityResult;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * Vue側からネイティブのバックグラウンド送信サービスを操作するためのプラグイン
 * <p>
 * JS側: {@code registerPlugin('NomadPulseNative')}（src/js/nativeService.ts）
 * </p>
 */
@CapacitorPlugin(name = "NomadPulseNative")
public class NomadPulseNativePlugin extends Plugin {

    @Override
    public void load() {
        super.load();
        // ネイティブの位置情報サービスが取得した位置を、画面（Vue）に "location" イベントで渡す
        LocationForegroundService.setLocationUpdateListener(location -> notifyListeners("location", toJs(location)));
    }

    @Override
    protected void handleOnDestroy() {
        LocationForegroundService.setLocationUpdateListener(null);
        super.handleOnDestroy();
    }

    /** Vue側が位置情報の送信に成功したことをネイティブ側に伝える */
    @PluginMethod
    public void markSent(PluginCall call) {
        LocationForegroundService.markSentByWeb();
        call.resolve();
    }

    /** 最後に取得した位置を返す { location?: {...} } */
    @PluginMethod
    public void getLastLocation(PluginCall call) {
        JSObject ret = new JSObject();
        Location location = LocationForegroundService.getLastLocation();
        if (location != null) {
            ret.put("location", toJs(location));
        }
        call.resolve(ret);
    }

    /**
     * ネイティブ側に溜まったタイムライン用の位置を古い順に返す
     * { points: [{ latitude, longitude, time }] }
     * <p>
     * ここでは消さない。Vue側がタイムラインに取り込んで保存できたら、
     * {@link #clearTimelinePoints} で取り込んだ分だけ消す。
     * </p>
     */
    @PluginMethod
    public void getTimelinePoints(PluginCall call) {
        JSArray points = new JSArray();
        for (TimelinePointQueue.Point point : TimelinePointQueue.peek(getContext())) {
            JSObject obj = new JSObject();
            obj.put("latitude", point.lat);
            obj.put("longitude", point.lng);
            obj.put("time", point.time);
            points.put(obj);
        }
        JSObject ret = new JSObject();
        ret.put("points", points);
        call.resolve(ret);
    }

    /** 指定時刻（upTo）までのタイムライン用の位置を取り込み済みとして消す */
    @PluginMethod
    public void clearTimelinePoints(PluginCall call) {
        Long upTo = call.getLong("upTo", 0L);
        TimelinePointQueue.clearUpTo(getContext(), upTo == null ? 0L : upTo);
        call.resolve();
    }

    private static JSObject toJs(Location location) {
        JSObject obj = new JSObject();
        obj.put("latitude", location.getLatitude());
        obj.put("longitude", location.getLongitude());
        obj.put("accuracy", location.getAccuracy());
        obj.put("time", location.getTime());
        obj.put("provider", location.getProvider());
        return obj;
    }

    /**
     * ログイン情報と位置情報共有の設定を保存し、必要ならサービスを起動する
     */
    @PluginMethod
    public void syncConfig(PluginCall call) {
        try {
            SharedPreferences.Editor e = NomadPulseConfig.prefs(getContext()).edit();
            e.putBoolean("guest", call.getBoolean("guest", true));
            e.putString("userId", call.getString("userId", ""));
            e.putString("userToken", call.getString("userToken", ""));
            e.putString("apiId", call.getString("apiId", ""));
            e.putString("apiToken", call.getString("apiToken", ""));
            e.putString("apiPassword", call.getString("apiPassword", ""));
            e.putString("apiUrl", call.getString("apiUrl", NomadPulseConfig.DEFAULT_API_URL));

            e.putBoolean("smartLocation", call.getBoolean("smartLocation", true));
            e.putBoolean("pause", call.getBoolean("pause", false));
            e.putBoolean("shareTimeEnabled", call.getBoolean("shareTimeEnabled", false));
            e.putInt("shareTimeStartHour", call.getInt("shareTimeStartHour", 0));
            e.putInt("shareTimeStartMin", call.getInt("shareTimeStartMin", 0));
            e.putInt("shareTimeEndHour", call.getInt("shareTimeEndHour", 0));
            e.putInt("shareTimeEndMin", call.getInt("shareTimeEndMin", 0));
            e.putBoolean("shareLocationEnabled", call.getBoolean("shareLocationEnabled", false));
            e.putLong("shareLocationCenterLat", Double.doubleToLongBits(call.getDouble("shareLocationCenterLat", 0d)));
            e.putLong("shareLocationCenterLng", Double.doubleToLongBits(call.getDouble("shareLocationCenterLng", 0d)));
            e.putLong("shareLocationDistance", Double.doubleToLongBits(call.getDouble("shareLocationDistance", 0d)));
            e.apply();

            // アプリ表示中なので、権限があればここでサービスを起動できる
            // （初回起動で権限を許可した直後でも、アプリの再起動なしで送信できるようにする）
            boolean started = LocationForegroundService.start(getContext(), false);
            // スマート／従来の切替を、動いているサービスへ即座に反映する
            LocationForegroundService.onConfigChanged();

            JSObject ret = new JSObject();
            ret.put("serviceStarted", started);
            call.resolve(ret);
        } catch (Exception ex) {
            call.reject("syncConfig failed: " + ex.getMessage(), ex);
        }
    }

    /**
     * サービスを起動する（位置情報の権限を許可した直後などに呼ぶ）
     */
    @PluginMethod
    public void startService(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("serviceStarted", LocationForegroundService.start(getContext(), false));
        call.resolve(ret);
    }

    // -----------------------------------------------------------------------
    // ステータスバー・ナビゲーションバー
    // -----------------------------------------------------------------------

    /**
     * ステータスバー・ナビゲーションバーの背景色とアイコンの色をアプリのテーマに合わせる
     * <p>
     * Android 15以上では WebView をバーの間に収めているので、バーの裏には
     * ウィンドウの背景が見える。その色をアプリの画面の色に合わせる。
     * </p>
     * { backgroundColor: '#RRGGBB', dark: boolean }
     */
    @PluginMethod
    public void setSystemBarsStyle(PluginCall call) {
        String backgroundColor = call.getString("backgroundColor", null);
        boolean dark = Boolean.TRUE.equals(call.getBoolean("dark", false));
        getActivity().runOnUiThread(() -> {
            try {
                Window window = getActivity().getWindow();
                View decorView = window.getDecorView();
                if (backgroundColor != null) {
                    decorView.setBackgroundColor(Color.parseColor(backgroundColor));
                }
                WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(window, decorView);
                // 背景が明るいときは暗いアイコンにする
                controller.setAppearanceLightStatusBars(!dark);
                controller.setAppearanceLightNavigationBars(!dark);
                call.resolve();
            } catch (Exception e) {
                call.reject("setSystemBarsStyle failed: " + e.getMessage(), e);
            }
        });
    }

    // -----------------------------------------------------------------------
    // バッテリー最適化
    // -----------------------------------------------------------------------

    /**
     * このアプリのバッテリー最適化が無効（＝バッテリー使用量「制限なし」）になっているか
     */
    @PluginMethod
    public void isIgnoringBatteryOptimizations(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("ignoring", isIgnoringBatteryOptimizations());
        call.resolve(ret);
    }

    /**
     * このアプリだけのバッテリー最適化を無効にする画面を開く
     * <p>
     * 「バッテリーの最適化を停止しますか？」という Nomad Pulse 専用の確認ダイアログを出し、
     * 「許可」を押すだけで「制限なし」になる。
     * ダイアログを出せない機種では、Nomad Pulse のアプリ情報画面を開く。
     * 画面から戻ってきた時点の状態を { ignoring: boolean, opened: boolean } で返す。
     * </p>
     */
    @SuppressLint("BatteryLife")
    @PluginMethod
    public void openBatteryOptimizationSettings(PluginCall call) {
        if (isIgnoringBatteryOptimizations()) {
            JSObject ret = new JSObject();
            ret.put("ignoring", true);
            ret.put("opened", false);
            call.resolve(ret);
            return;
        }
        Uri packageUri = Uri.parse("package:" + getContext().getPackageName());
        Intent[] candidates = new Intent[] {
            // Nomad Pulse 専用の確認ダイアログ
            new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri),
            // ダイアログが使えない機種向け：Nomad Pulse のアプリ情報画面（「バッテリー」から変更）
            new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri),
        };
        for (Intent intent : candidates) {
            if (intent.resolveActivity(getContext().getPackageManager()) == null) {
                continue;
            }
            try {
                startActivityForResult(call, intent, "batteryOptimizationResult");
                return;
            } catch (Exception e) {
                Log.w("NomadPulseNative", "画面を開けませんでした: " + intent.getAction(), e);
            }
        }
        call.reject("バッテリー設定画面を開けませんでした");
    }

    @ActivityCallback
    private void batteryOptimizationResult(PluginCall call, ActivityResult result) {
        if (call == null) {
            return;
        }
        JSObject ret = new JSObject();
        ret.put("ignoring", isIgnoringBatteryOptimizations());
        ret.put("opened", true);
        call.resolve(ret);
    }

    private boolean isIgnoringBatteryOptimizations() {
        PowerManager pm = (PowerManager) getContext().getSystemService(Context.POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(getContext().getPackageName());
    }
}
