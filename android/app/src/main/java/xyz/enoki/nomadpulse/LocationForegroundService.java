package xyz.enoki.nomadpulse;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 位置情報をバックグラウンドで取得し、サーバーへ送信するフォアグラウンドサービス
 * <p>
 * アプリ（WebView）が動いている間は Vue 側が送信しているので、このサービスは送信しない。
 * タスクキル後や、端末起動後にまだアプリを開いていない間は、このサービスが
 * 位置情報を取得して updateGeoLocation.php に直接送信する。
 * </p>
 */
public class LocationForegroundService extends Service {
    private static final String TAG = "NomadPulseService";
    private static final String CHANNEL_ID = "LocationServiceChannel";
    private static final int NOTIFICATION_ID = 1;
    static final String ACTION_RESTART_SERVICE = "xyz.enoki.nomadpulse.ACTION_RESTART_SERVICE";

    // -----------------------------------------------------------------------
    // 省電力のための適応間隔（P1）と変化駆動送信（P2）
    // 移動中は従来どおり細かく取得し、静止が続いたら取得も送信も大幅に間引く。
    // 静止からの再開は、加速度センサー（権限不要）と定期位置確認の二重構えで拾う。
    // -----------------------------------------------------------------------

    /** 移動中のGPS更新間隔と最小移動距離 */
    private static final long MOVING_GPS_MIN_TIME_MS = 10_000L;
    private static final float MOVING_GPS_MIN_DISTANCE_M = 5f;
    /** 移動中のネットワーク位置の更新間隔（止まっていても定期的に届くよう距離0） */
    private static final long MOVING_NETWORK_MIN_TIME_MS = 30_000L;
    /** 静止中のGPS／ネットワーク位置の更新間隔（移動再開の定期確認を兼ねる） */
    private static final long STATIONARY_MIN_TIME_MS = 5 * 60_000L;
    private static final float STATIONARY_GPS_MIN_DISTANCE_M = 25f;
    /** この半径の中に留まり続けたら静止候補（精度が悪い時は半径を広げる） */
    private static final float STATIONARY_RADIUS_M = 25f;
    /** 静止と確定するまでの時間 */
    private static final long STATIONARY_CONFIRM_MS = 3 * 60_000L;
    /** 静止のアンカーからこの距離以上離れたら移動再開とみなす */
    private static final float RESUME_DISTANCE_M = 50f;
    /** この速度以上で動いていたら静止候補をリセットする（m/s） */
    private static final float MOVING_SPEED_MPS = 2f;
    /** 加速度センサーのサンプリング間隔と配信バッチの最大遅延（マイクロ秒） */
    private static final int ACCEL_SAMPLING_PERIOD_US = 1_000_000;
    private static final int ACCEL_MAX_REPORT_LATENCY_US = 10_000_000;
    /** 重力を引いた加速度がこれを超えたら「揺れている」サンプルと数える（m/s^2） */
    private static final double ACCEL_MOTION_THRESHOLD = 1.2;
    /** 揺れサンプルがこの回数・この時間幅で続いたら移動再開とみなす */
    private static final int ACCEL_MOTION_SAMPLES = 4;
    private static final long ACCEL_MOTION_WINDOW_MS = 10_000L;

    // -----------------------------------------------------------------------
    // 他アプリの測位への相乗り（パッシブ位置）
    // PASSIVE_PROVIDER は自分では測位を起動せず、他アプリやサービスが測位した
    // 時だけ位置を受け取る。60秒以内・精度50m以内の記録が来ている間は
    // 自前GPSの登録を解除し、来なくなったら自前測位に戻る。
    // -----------------------------------------------------------------------

    /** パッシブ位置の配信間隔（他アプリが1Hzで測位していても間引く） */
    private static final long PASSIVE_MIN_TIME_MS = 10_000L;
    /** 最後のパッシブ記録がこの時間以内なら相乗りを続ける */
    private static final long PASSIVE_FRESH_MS = 60_000L;
    /** 相乗りに使える精度の上限 */
    private static final float PASSIVE_MAX_ACCURACY_M = 50f;
    /** 移動中に相乗りへ入る時の鮮度上限（速度が分かる場合は移動量で判定する） */
    private static final long PASSIVE_MOVING_MAX_AGE_MS = 15_000L;
    /** 相乗り中も残すネットワーク位置の間隔（移動中。相乗りが途切れた時の受け皿） */
    private static final long PASSIVE_NETWORK_MIN_TIME_MS = 60_000L;

    /** 送信の最短間隔 */
    private static final long MIN_SEND_INTERVAL_MS = 10_000L;
    /** 前回送信位置からこの距離以上動いたら送信する（変化駆動送信） */
    private static final float SEND_DISTANCE_M = 25f;
    /** 移動がなくてもこの間隔で最後の位置を再送する（最終取得時刻を更新するため） */
    private static final long MOVING_HEARTBEAT_INTERVAL_MS = 60_000L;
    private static final long STATIONARY_HEARTBEAT_INTERVAL_MS = 5 * 60_000L;
    /** heartbeat判定のチェック間隔（CPUを起こすものではなく、起きた時に確認するだけ） */
    private static final long HEARTBEAT_CHECK_MS = 30_000L;
    /** これより古い位置情報は送信しない */
    private static final long MAX_LOCATION_AGE_MS = 30 * 60_000L;
    /** 精度比較で「より新しい」とみなす時間差 */
    private static final long SIGNIFICANT_TIME_DELTA_MS = 60_000L;
    /**
     * Vue側がこの時間以内に送信していれば、ネイティブ側は送信しない
     * （Vue側は地図表示中に30秒間隔で送受信をまとめて行うので、それより長く取る）
     */
    private static final long WEB_SENT_GRACE_MS = 45_000L;

    /** Vue側が最後に送信に成功した時刻（elapsedRealtime） */
    private static volatile long lastWebSentElapsed = 0;

    /**
     * Vue側が位置情報の送信に成功したことを記録する
     * <p>
     * アプリがバックグラウンドに回ると WebView のタイマーは間引かれたり止まったりするので、
     * 「画面が生きているか」ではなく「Vue側が実際に送れているか」で、ネイティブ側が送るか決める。
     * </p>
     */
    public static void markSentByWeb() {
        lastWebSentElapsed = SystemClock.elapsedRealtime();
        LocationForegroundService service = instance;
        if (service != null) {
            service.onLocationSent();
        }
    }

    /** 設定が同期されたら、取得モードの切替を反映する */
    public static void onConfigChanged() {
        LocationForegroundService service = instance;
        if (service != null && service.workerHandler != null) {
            service.workerHandler.post(service::applyConfigChange);
        }
    }

    /** 動いているサービス（通知の更新用） */
    private static volatile LocationForegroundService instance;
    /** 通知に表示している最終送信時刻（分単位、同じなら通知を更新しない） */
    private volatile String lastSentLabel = null;

    /** このプロセスでサービスが動いているか */
    private static volatile boolean running = false;

    /** 画面（Vue）へ位置を渡すためのリスナー */
    public interface LocationUpdateListener {
        void onLocation(Location location);
    }

    private static volatile LocationUpdateListener locationUpdateListener;
    /** 最後に取得した一番よい位置 */
    private static volatile Location lastLocation;

    /** 画面へ位置を渡すリスナーを設定する（null で解除） */
    public static void setLocationUpdateListener(LocationUpdateListener listener) {
        locationUpdateListener = listener;
    }

    /** 最後に取得した位置（まだなければ null） */
    public static Location getLastLocation() {
        return lastLocation;
    }

    private LocationManager locationManager;
    private HandlerThread workerThread;
    private volatile Handler workerHandler;
    private ExecutorService sendExecutor;
    private boolean locationUpdatesStarted = false;
    /** 前面化に失敗して終了した場合は再起動を予約しない（再起動ループ防止） */
    private boolean stoppedByFailure = false;

    private SensorManager sensorManager;
    private Sensor accelerometer;
    private boolean accelerometerStarted = false;

    // 以下は workerThread 上でのみ読み書きする
    private Location bestLocation;
    private long lastSentElapsed = 0;
    /** 最後に送信を試みた位置（変化駆動送信の比較対象） */
    private Location lastSentLocation;
    /** 静止モードかどうか（取得間隔とheartbeat間隔が変わる） */
    private boolean stationary = false;
    /** 静止判定のアンカー位置と、そこに留まり始めた時刻（elapsedRealtime） */
    private Location stationaryAnchor;
    private long stationaryAnchorSinceElapsed = 0;
    /** 加速度の揺れサンプルの数と、最初の揺れの時刻（elapsedRealtime） */
    private int accelMotionCount = 0;
    private long accelMotionFirstElapsed = 0;
    /** 他アプリの測位に相乗り中かどうか（自前GPSの登録を解除している） */
    private boolean passiveMode = false;
    /** 最後に使えたパッシブ記録の測位時刻（elapsedRealtime） */
    private long lastPassiveElapsed = 0;
    private boolean passiveUpdatesStarted = false;
    /** スマートな位置情報取得（適応間隔・変化駆動・相乗り）を使うか。開発者オプションで切替 */
    private volatile boolean smartLocation = true;

    private final LocationListener locationListener = new LocationListener() {
        @Override
        public void onLocationChanged(@NonNull Location location) {
            handleNewLocation(location, false);
        }

        // Android 10以前ではデフォルト実装がなく、呼ばれるとクラッシュするため明示的に実装する
        @Override
        public void onStatusChanged(String provider, int status, Bundle extras) {}

        @Override
        public void onProviderEnabled(@NonNull String provider) {}

        @Override
        public void onProviderDisabled(@NonNull String provider) {}
    };

    /** 他アプリの測位に相乗るためのリスナー（自分では測位を起動しない） */
    private final LocationListener passiveListener = new LocationListener() {
        @Override
        public void onLocationChanged(@NonNull Location location) {
            handleNewLocation(location, true);
        }

        @Override
        public void onStatusChanged(String provider, int status, Bundle extras) {}

        @Override
        public void onProviderEnabled(@NonNull String provider) {}

        @Override
        public void onProviderDisabled(@NonNull String provider) {}
    };

    private final Runnable heartbeat = new Runnable() {
        @Override
        public void run() {
            expirePassiveModeIfStale();
            maybeSend();
            if (workerHandler != null) {
                workerHandler.postDelayed(this, HEARTBEAT_CHECK_MS);
            }
        }
    };

    /**
     * 静止中だけ登録する加速度センサー。
     * 生の加速度は権限不要で、位置情報フォアグラウンドサービスの中なら
     * バックグラウンドでもイベントを受け取れる。
     * 深いスリープからCPUを起こす保証はないので、移動再開の検知は
     * 静止中の定期位置確認（5分間隔）と二重構えにする。
     */
    private final SensorEventListener accelerometerListener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent event) {
            double magnitude = Math.sqrt(
                event.values[0] * event.values[0]
                    + event.values[1] * event.values[1]
                    + event.values[2] * event.values[2]
            );
            if (Math.abs(magnitude - SensorManager.GRAVITY_EARTH) < ACCEL_MOTION_THRESHOLD) {
                return;
            }
            long nowElapsed = SystemClock.elapsedRealtime();
            if (accelMotionCount == 0 || nowElapsed - accelMotionFirstElapsed > ACCEL_MOTION_WINDOW_MS) {
                accelMotionCount = 1;
                accelMotionFirstElapsed = nowElapsed;
                return;
            }
            accelMotionCount++;
            if (accelMotionCount >= ACCEL_MOTION_SAMPLES && stationary) {
                Log.d(TAG, "加速度センサーで移動再開を検知しました");
                exitStationary(bestLocation);
                maybeSend();
            }
        }

        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) {}
    };

    // -----------------------------------------------------------------------
    // 起動
    // -----------------------------------------------------------------------

    /**
     * サービスを起動する
     *
     * @param fromBackground アプリが画面に出ていない状態（起動完了・再起動アラームなど）から呼ぶ場合 true
     * @return 起動を要求できたら true
     */
    public static boolean start(Context context, boolean fromBackground) {
        if (!PermissionUtils.hasLocationPermissions(context)) {
            Log.w(TAG, "位置情報の権限がないため、サービスを起動しません");
            return false;
        }
        // バックグラウンドから位置情報のサービスを起動するには「常に許可」が必要（Android 10以上）
        if (fromBackground && !PermissionUtils.hasBackgroundLocationPermission(context)) {
            Log.w(TAG, "バックグラウンドの位置情報権限（常に許可）がないため、サービスを起動しません");
            return false;
        }
        if (fromBackground && running) {
            return true;
        }
        try {
            Intent intent = new Intent(context, LocationForegroundService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
            return true;
        } catch (Exception e) {
            // Android 12以上でバックグラウンドからの起動が許可されない場合など
            Log.e(TAG, "サービスを起動できませんでした", e);
            return false;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        instance = this;
        createNotificationChannel();
        sendExecutor = Executors.newSingleThreadExecutor();
        workerThread = new HandlerThread("NomadPulseLocation");
        workerThread.start();
        workerHandler = new Handler(workerThread.getLooper());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            } else {
                startForeground(NOTIFICATION_ID, buildNotification());
            }
        } catch (Exception e) {
            // 権限不足やバックグラウンド起動制限で前面化できなかった場合はクラッシュさせずに終了する
            Log.e(TAG, "startForeground に失敗しました", e);
            stoppedByFailure = true;
            stopSelf();
            return START_NOT_STICKY;
        }

        startLocationUpdates();
        return START_STICKY;
    }

    // -----------------------------------------------------------------------
    // 位置情報の取得
    // -----------------------------------------------------------------------

    private void startLocationUpdates() {
        if (locationUpdatesStarted) {
            return;
        }
        if (!PermissionUtils.hasLocationPermissions(this)) {
            Log.w(TAG, "位置情報の権限がないため、取得を開始しません");
            return;
        }
        locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (locationManager == null) {
            return;
        }
        smartLocation = NomadPulseConfig.load(this).smartLocation;

        if (!applyLocationIntervals()) {
            return;
        }
        locationUpdatesStarted = true;
        startPassiveUpdates();

        // 直近の既知の位置で、すぐに1回送信できるようにする
        for (String provider : locationManager.getAllProviders()) {
            if (LocationManager.PASSIVE_PROVIDER.equals(provider)) {
                continue;
            }
            try {
                Location last = locationManager.getLastKnownLocation(provider);
                if (last != null) {
                    handleNewLocation(last, false);
                }
            } catch (SecurityException | IllegalArgumentException ignored) {}
        }
        // 他アプリの最後の記録が1分以内なら、最初から相乗りモードで始める
        // （getLastKnownLocation はキャッシュを返すだけで測位を起動しない）
        try {
            Location lastPassive = locationManager.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER);
            if (lastPassive != null) {
                handleNewLocation(lastPassive, true);
            }
        } catch (SecurityException | IllegalArgumentException ignored) {}

        workerHandler.postDelayed(heartbeat, HEARTBEAT_CHECK_MS);
    }

    /**
     * 現在のモード（移動中／静止中）に合わせた間隔で位置情報の取得を登録し直す
     *
     * @return どちらかのプロバイダーで登録できたら true
     */
    private boolean applyLocationIntervals() {
        if (locationManager == null) {
            return false;
        }
        try {
            locationManager.removeUpdates(locationListener);
        } catch (Exception ignored) {}
        boolean effectiveStationary = smartLocation && stationary;
        boolean effectivePassive = smartLocation && passiveMode;
        long gpsMinTime = effectiveStationary ? STATIONARY_MIN_TIME_MS : MOVING_GPS_MIN_TIME_MS;
        float gpsMinDistance = effectiveStationary ? STATIONARY_GPS_MIN_DISTANCE_M : MOVING_GPS_MIN_DISTANCE_M;
        long networkMinTime;
        if (effectivePassive) {
            // 相乗り中は自前GPSを止め、ネットワーク位置だけ受け皿として残す
            networkMinTime = effectiveStationary ? STATIONARY_MIN_TIME_MS : PASSIVE_NETWORK_MIN_TIME_MS;
        } else {
            networkMinTime = effectiveStationary ? STATIONARY_MIN_TIME_MS : MOVING_NETWORK_MIN_TIME_MS;
        }
        List<String> providers = locationManager.getAllProviders();
        boolean requested = false;
        // 無効なプロバイダーでも登録しておけば、有効になった時点で配信される
        if (!effectivePassive && providers.contains(LocationManager.GPS_PROVIDER)) {
            requested |= requestUpdates(LocationManager.GPS_PROVIDER, gpsMinTime, gpsMinDistance);
        }
        if (providers.contains(LocationManager.NETWORK_PROVIDER)) {
            requested |= requestUpdates(LocationManager.NETWORK_PROVIDER, networkMinTime, 0f);
        }
        Log.d(TAG, "位置情報の取得間隔を切り替えました: "
            + (!smartLocation ? "従来" : effectivePassive ? "相乗り" : effectiveStationary ? "静止" : "移動")
            + " GPS=" + (effectivePassive ? "停止" : gpsMinTime + "ms")
            + " ネットワーク=" + networkMinTime + "ms");
        return requested;
    }

    /** パッシブ位置（他アプリの測位への相乗り）の登録を開始する */
    private void startPassiveUpdates() {
        if (passiveUpdatesStarted || !smartLocation || locationManager == null) {
            return;
        }
        if (!locationManager.getAllProviders().contains(LocationManager.PASSIVE_PROVIDER)) {
            return;
        }
        try {
            locationManager.requestLocationUpdates(
                LocationManager.PASSIVE_PROVIDER,
                PASSIVE_MIN_TIME_MS,
                0f,
                passiveListener,
                workerThread.getLooper()
            );
            passiveUpdatesStarted = true;
        } catch (SecurityException | IllegalArgumentException e) {
            Log.e(TAG, "パッシブ位置の取得を開始できませんでした", e);
        }
    }

    private void stopPassiveUpdates() {
        if (passiveUpdatesStarted && locationManager != null) {
            try {
                locationManager.removeUpdates(passiveListener);
            } catch (Exception ignored) {}
        }
        passiveUpdatesStarted = false;
        passiveMode = false;
    }

    /**
     * パッシブ記録が相乗りに使えるか判定する
     * 最後の記録が60秒以内で精度50m以内なら使う。移動中は古い位置を
     * 現在地として扱わないよう、15秒以内か速度×経過時間が25m以内に限る。
     */
    private boolean isUsablePassiveLocation(Location location) {
        if (!location.hasAccuracy() || location.getAccuracy() > PASSIVE_MAX_ACCURACY_M) {
            return false;
        }
        long ageMs = SystemClock.elapsedRealtime() - location.getElapsedRealtimeNanos() / 1_000_000L;
        if (ageMs < 0 || ageMs > PASSIVE_FRESH_MS) {
            return false;
        }
        if (stationary || ageMs <= PASSIVE_MOVING_MAX_AGE_MS) {
            return true;
        }
        return location.hasSpeed() && location.getSpeed() * ageMs / 1000f <= SEND_DISTANCE_M;
    }

    /** パッシブ記録が60秒途切れたら相乗りをやめて自前測位に戻る（workerThread 上で呼ぶ） */
    private void expirePassiveModeIfStale() {
        if (passiveMode
            && SystemClock.elapsedRealtime() - lastPassiveElapsed > PASSIVE_FRESH_MS) {
            passiveMode = false;
            Log.d(TAG, "パッシブ位置が途切れたため自前測位に戻ります");
            applyLocationIntervals();
        }
    }

    /** 設定変更（スマート／従来の切替）を反映する（workerThread 上で呼ぶ） */
    private void applyConfigChange() {
        boolean newSmart = NomadPulseConfig.load(this).smartLocation;
        if (newSmart == smartLocation && locationUpdatesStarted) {
            return;
        }
        smartLocation = newSmart;
        if (!smartLocation) {
            passiveMode = false;
            stationary = false;
            stopPassiveUpdates();
            stopAccelerometer();
        } else {
            startPassiveUpdates();
        }
        if (locationUpdatesStarted) {
            applyLocationIntervals();
        }
        Log.d(TAG, "位置情報取得モードを切り替えました: " + (smartLocation ? "スマート" : "従来"));
    }

    /** 静止中だけ加速度センサーを登録する（移動再開の検知用） */
    private void startAccelerometer() {
        if (accelerometerStarted) {
            return;
        }
        if (sensorManager == null) {
            sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        }
        if (sensorManager == null) {
            return;
        }
        if (accelerometer == null) {
            accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        }
        if (accelerometer == null) {
            Log.w(TAG, "加速度センサーがないため、定期位置確認だけで移動再開を検知します");
            return;
        }
        if (accelerometer.getFifoMaxEventCount() == 0) {
            // バッチ配信ができない機種では1HzでもCPU起床が増えて省電力にならないため使わない
            Log.w(TAG, "加速度センサーのバッチ配信ができないため、定期位置確認だけで移動再開を検知します");
            return;
        }
        accelerometerStarted = sensorManager.registerListener(
            accelerometerListener,
            accelerometer,
            ACCEL_SAMPLING_PERIOD_US,
            ACCEL_MAX_REPORT_LATENCY_US,
            workerHandler
        );
    }

    private void stopAccelerometer() {
        if (accelerometerStarted && sensorManager != null) {
            sensorManager.unregisterListener(accelerometerListener);
        }
        accelerometerStarted = false;
        accelMotionCount = 0;
    }

    /**
     * 新しい位置から静止／移動の状態を更新する（workerThread 上で呼ぶ）
     * 静止が3分続いたら取得間隔を5分に落とし、アンカーから50m離れたら戻す。
     */
    private void updateStationaryState(Location location) {
        if (!smartLocation) {
            return;
        }
        if (location == null || System.currentTimeMillis() - location.getTime() > MAX_LOCATION_AGE_MS) {
            return;
        }
        long nowElapsed = SystemClock.elapsedRealtime();
        if (stationary) {
            if (stationaryAnchor != null
                && location.distanceTo(stationaryAnchor) >= RESUME_DISTANCE_M) {
                Log.d(TAG, "位置の移動で移動再開を検知しました");
                exitStationary(location);
            }
            return;
        }
        float radius = STATIONARY_RADIUS_M;
        if (location.hasAccuracy()) {
            // 精度が悪い場所ではGPSの揺れだけで静止判定がリセットされないよう半径を広げる
            radius = Math.max(radius, Math.min(location.getAccuracy(), 75f));
        }
        boolean movingFast = location.hasSpeed() && location.getSpeed() >= MOVING_SPEED_MPS;
        if (stationaryAnchor == null || movingFast
            || location.distanceTo(stationaryAnchor) > radius) {
            stationaryAnchor = new Location(location);
            stationaryAnchorSinceElapsed = nowElapsed;
            return;
        }
        if (nowElapsed - stationaryAnchorSinceElapsed >= STATIONARY_CONFIRM_MS) {
            stationary = true;
            applyLocationIntervals();
            startAccelerometer();
            Log.d(TAG, "静止と判定しました。取得間隔を落とします");
        }
    }

    /** 静止モードを抜けて移動中の間隔に戻す（workerThread 上で呼ぶ） */
    private void exitStationary(Location location) {
        if (!stationary) {
            return;
        }
        stationary = false;
        stopAccelerometer();
        stationaryAnchor = location != null ? new Location(location) : null;
        stationaryAnchorSinceElapsed = SystemClock.elapsedRealtime();
        applyLocationIntervals();
    }

    private boolean requestUpdates(String provider, long minTimeMs, float minDistanceM) {
        try {
            locationManager.requestLocationUpdates(
                provider,
                minTimeMs,
                minDistanceM,
                locationListener,
                workerThread.getLooper()
            );
            return true;
        } catch (SecurityException | IllegalArgumentException e) {
            Log.e(TAG, "位置情報の取得を開始できませんでした: " + provider, e);
            return false;
        }
    }

    private void stopLocationUpdates() {
        stopAccelerometer();
        stopPassiveUpdates();
        if (locationManager != null) {
            try {
                locationManager.removeUpdates(locationListener);
            } catch (Exception ignored) {}
        }
        locationUpdatesStarted = false;
    }

    /** workerThread 上で呼ばれる（getLastKnownLocation 経由の初回のみメインスレッド） */
    private void handleNewLocation(final Location location, final boolean fromPassive) {
        if (Thread.currentThread() != workerThread) {
            Handler handler = workerHandler;
            if (handler != null) {
                handler.post(() -> handleNewLocation(location, fromPassive));
            }
            return;
        }
        if (fromPassive) {
            if (!smartLocation) {
                return;
            }
            if (isUsablePassiveLocation(location)) {
                lastPassiveElapsed = location.getElapsedRealtimeNanos() / 1_000_000L;
                if (!passiveMode) {
                    passiveMode = true;
                    Log.d(TAG, "他アプリの測位に相乗りします（自前GPSを停止）");
                    applyLocationIntervals();
                }
            }
        } else {
            expirePassiveModeIfStale();
        }
        if (isBetterLocation(location, bestLocation)) {
            bestLocation = location;
        }
        lastLocation = bestLocation;
        updateStationaryState(bestLocation);
        // タイムライン用に溜めておく（Vue側が止まっている間の記録。共有設定とは無関係）
        TimelinePointQueue.record(this, bestLocation);
        LocationUpdateListener listener = locationUpdateListener;
        if (listener != null && bestLocation != null) {
            try {
                listener.onLocation(bestLocation);
            } catch (Exception e) {
                Log.w(TAG, "画面への位置の通知に失敗しました", e);
            }
        }
        maybeSend();
    }

    /**
     * 新しい位置情報が現在のものより良いか判定する
     * （GPSの位置をネットワークの粗い位置で上書きしないようにする）
     */
    private static boolean isBetterLocation(Location location, Location current) {
        if (current == null) {
            return true;
        }
        long timeDelta = location.getTime() - current.getTime();
        if (timeDelta > SIGNIFICANT_TIME_DELTA_MS) {
            return true;
        }
        if (timeDelta < -SIGNIFICANT_TIME_DELTA_MS) {
            return false;
        }
        boolean isNewer = timeDelta > 0;
        float accuracyDelta = location.getAccuracy() - current.getAccuracy();
        boolean isMoreAccurate = accuracyDelta < 0;
        boolean isLessAccurate = accuracyDelta > 0;
        boolean isSignificantlyLessAccurate = accuracyDelta > 200;
        boolean isSameProvider = location.getProvider() != null
            && location.getProvider().equals(current.getProvider());

        if (isMoreAccurate) {
            return true;
        }
        if (isNewer && !isLessAccurate) {
            return true;
        }
        return isNewer && !isSignificantlyLessAccurate && isSameProvider;
    }

    // -----------------------------------------------------------------------
    // サーバーへの送信
    // -----------------------------------------------------------------------

    /** workerThread 上で呼ぶ */
    private void maybeSend() {
        final Location location = bestLocation;
        if (location == null) {
            return;
        }
        long nowElapsed = SystemClock.elapsedRealtime();
        if (nowElapsed - lastSentElapsed < MIN_SEND_INTERVAL_MS) {
            return;
        }
        // 変化駆動送信（スマート時のみ）：前回送信位置から25m以上動いた時だけ送り、
        // 動いていない間はheartbeat間隔（移動中60秒・静止中5分）でのみ再送する。
        // 従来モードでは毎回新規取得した位置をそのまま送る（最短10秒間隔＋30秒heartbeat）
        if (smartLocation) {
            long heartbeatInterval = stationary
                ? STATIONARY_HEARTBEAT_INTERVAL_MS
                : MOVING_HEARTBEAT_INTERVAL_MS;
            if (lastSentLocation != null
                && location.distanceTo(lastSentLocation) < SEND_DISTANCE_M
                && nowElapsed - lastSentElapsed < heartbeatInterval) {
                return;
            }
        }
        if (System.currentTimeMillis() - location.getTime() > MAX_LOCATION_AGE_MS) {
            return;
        }
        // Vue側が直近で送信できていれば、二重に送らない
        // （バックグラウンドでWebViewが止まっている間や、タスクキル後・端末起動後はこちらが送る）
        long webSentGrace = smartLocation ? WEB_SENT_GRACE_MS : 20_000L;
        if (nowElapsed - lastWebSentElapsed < webSentGrace) {
            return;
        }
        final NomadPulseConfig config = NomadPulseConfig.load(this);
        if (!config.isLoggedIn()) {
            return;
        }
        Calendar now = Calendar.getInstance();
        if (!config.shouldShareLocation(
            location.getLatitude(),
            location.getLongitude(),
            now.get(Calendar.HOUR_OF_DAY),
            now.get(Calendar.MINUTE)
        )) {
            return;
        }

        lastSentElapsed = nowElapsed;
        lastSentLocation = new Location(location);
        try {
            sendExecutor.execute(() -> sendLocation(location, config));
        } catch (Exception e) {
            Log.e(TAG, "送信処理を開始できませんでした", e);
        }
    }

    /** Vue側と同じく、パラメータはすべてHTTPヘッダーで送る */
    private void sendLocation(Location location, NomadPulseConfig config) {
        PowerManager.WakeLock wakeLock = null;
        HttpURLConnection conn = null;
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NomadPulse:SendLocation");
                wakeLock.acquire(30_000L);
            }

            // バッテリー情報（権限不要の sticky broadcast から取得）
            Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            String batteryLevel = "null";
            String batteryCharging = "null";
            if (battery != null) {
                int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                int status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                if (level >= 0 && scale > 0) {
                    batteryLevel = String.valueOf(level * 100f / scale);
                    batteryCharging = String.valueOf(
                        status == BatteryManager.BATTERY_STATUS_CHARGING
                            || status == BatteryManager.BATTERY_STATUS_FULL
                    );
                }
            }

            conn = (HttpURLConnection) new URL(config.apiUrl).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(15_000);
            conn.setReadTimeout(15_000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("id", config.userId);
            conn.setRequestProperty("token", config.userToken);
            conn.setRequestProperty("lat", String.valueOf(location.getLatitude()));
            conn.setRequestProperty("lng", String.valueOf(location.getLongitude()));
            conn.setRequestProperty("batteryLevel", batteryLevel);
            conn.setRequestProperty("batteryCharging", batteryCharging);
            conn.setRequestProperty("apiid", config.apiId);
            conn.setRequestProperty("apitoken", config.apiToken);
            conn.setRequestProperty("apipassword", config.apiPassword);
            try (OutputStream os = conn.getOutputStream()) {
                os.write("{}".getBytes(StandardCharsets.UTF_8));
            }

            int code = conn.getResponseCode();
            String body = readBody(code >= 400 ? conn.getErrorStream() : conn.getInputStream());
            Log.d(TAG, "位置情報を送信しました: " + code + " " + body);
            if (code >= 200 && code < 300) {
                onLocationSent();
            }
        } catch (Exception e) {
            Log.e(TAG, "位置情報の送信に失敗しました", e);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
        }
    }

    private static String readBody(InputStream in) {
        if (in == null) {
            return "";
        }
        try (InputStream is = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            int n;
            while ((n = is.read(buf)) != -1 && out.size() < 4096) {
                out.write(buf, 0, n);
            }
            return out.toString("UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    // -----------------------------------------------------------------------
    // ライフサイクル
    // -----------------------------------------------------------------------

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        // 通常はタスクを消してもサービスは動き続けるが、
        // 機種によってはプロセスごと終了されるため、念のため再起動を予約しておく
        scheduleRestart(this);
    }

    @Override
    public void onDestroy() {
        running = false;
        if (instance == this) {
            instance = null;
        }
        stopLocationUpdates();
        if (workerHandler != null) {
            workerHandler.removeCallbacksAndMessages(null);
            workerHandler = null;
        }
        if (workerThread != null) {
            workerThread.quitSafely();
        }
        if (sendExecutor != null) {
            sendExecutor.shutdown();
        }
        if (!stoppedByFailure) {
            scheduleRestart(this);
        }
        super.onDestroy();
    }

    /**
     * 数秒後にサービスを再起動するアラームを予約する
     * <p>
     * Android 12以上では、正確なアラーム（setExactAndAllowWhileIdle）経由でないと
     * バックグラウンドからフォアグラウンドサービスを起動できない。
     * </p>
     */
    static void scheduleRestart(Context context) {
        if (!PermissionUtils.hasBackgroundLocationPermission(context)) {
            return;
        }
        try {
            Intent intent = new Intent(context, ServiceRestartReceiver.class);
            intent.setAction(ACTION_RESTART_SERVICE);
            intent.setPackage(context.getPackageName());
            PendingIntent pendingIntent = PendingIntent.getBroadcast(
                context,
                1,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );
            AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (alarmManager == null) {
                return;
            }
            long triggerAt = SystemClock.elapsedRealtime() + 5_000L;
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent);
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent);
            }
        } catch (Exception e) {
            Log.e(TAG, "再起動アラームを予約できませんでした", e);
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // -----------------------------------------------------------------------
    // 通知
    // -----------------------------------------------------------------------

    /**
     * 送信に成功したら、通知に最終送信時刻を表示する（Vue側・ネイティブ側どちらの送信でも）
     * 送れているかを、通知を見るだけで確認できるようにするため
     */
    private void onLocationSent() {
        String label = new SimpleDateFormat("H:mm", Locale.JAPAN).format(new Date());
        if (label.equals(lastSentLabel)) {
            return;
        }
        lastSentLabel = label;
        try {
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.notify(NOTIFICATION_ID, buildNotification());
            }
        } catch (Exception e) {
            Log.w(TAG, "通知を更新できませんでした", e);
        }
    }

    private Notification buildNotification() {
        Intent notificationIntent = new Intent(this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(
            this,
            0,
            notificationIntent,
            PendingIntent.FLAG_IMMUTABLE
        );
        return new NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("NomadPulse")
            .setContentText(lastSentLabel == null
                ? "バックグラウンドで位置情報を取得しています"
                : "位置情報を共有しています（最終送信 " + lastSentLabel + "）")
            .setOnlyAlertOnce(true)
            .setSmallIcon(R.drawable.ic_location_status)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel serviceChannel = new NotificationChannel(
                CHANNEL_ID,
                "Location Service Channel",
                NotificationManager.IMPORTANCE_LOW
            );
            serviceChannel.setDescription("位置情報サービスの通知チャンネル");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(serviceChannel);
            }
        }
    }
}
