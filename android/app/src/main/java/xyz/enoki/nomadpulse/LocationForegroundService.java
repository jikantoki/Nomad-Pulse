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

    /** GPSの更新間隔と最小移動距離 */
    private static final long GPS_MIN_TIME_MS = 10_000L;
    private static final float GPS_MIN_DISTANCE_M = 5f;
    /** ネットワーク位置の更新間隔（止まっていても定期的に届くよう距離0） */
    private static final long NETWORK_MIN_TIME_MS = 30_000L;
    /** 送信の最短間隔 */
    private static final long MIN_SEND_INTERVAL_MS = 10_000L;
    /** 移動がなくてもこの間隔で最後の位置を再送する（最終取得時刻を更新するため） */
    private static final long HEARTBEAT_INTERVAL_MS = 30_000L;
    /** これより古い位置情報は送信しない */
    private static final long MAX_LOCATION_AGE_MS = 30 * 60_000L;
    /** 精度比較で「より新しい」とみなす時間差 */
    private static final long SIGNIFICANT_TIME_DELTA_MS = 60_000L;
    /** Vue側がこの時間以内に送信していれば、ネイティブ側は送信しない */
    private static final long WEB_SENT_GRACE_MS = 20_000L;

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

    // 以下は workerThread 上でのみ読み書きする
    private Location bestLocation;
    private long lastSentElapsed = 0;

    private final LocationListener locationListener = new LocationListener() {
        @Override
        public void onLocationChanged(@NonNull Location location) {
            handleNewLocation(location);
        }

        // Android 10以前ではデフォルト実装がなく、呼ばれるとクラッシュするため明示的に実装する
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
            if (SystemClock.elapsedRealtime() - lastSentElapsed >= HEARTBEAT_INTERVAL_MS) {
                maybeSend();
            }
            if (workerHandler != null) {
                workerHandler.postDelayed(this, HEARTBEAT_INTERVAL_MS);
            }
        }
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

        List<String> providers = locationManager.getAllProviders();
        boolean requested = false;
        // 無効なプロバイダーでも登録しておけば、有効になった時点で配信される
        if (providers.contains(LocationManager.GPS_PROVIDER)) {
            requested |= requestUpdates(LocationManager.GPS_PROVIDER, GPS_MIN_TIME_MS, GPS_MIN_DISTANCE_M);
        }
        if (providers.contains(LocationManager.NETWORK_PROVIDER)) {
            requested |= requestUpdates(LocationManager.NETWORK_PROVIDER, NETWORK_MIN_TIME_MS, 0f);
        }
        if (!requested) {
            return;
        }
        locationUpdatesStarted = true;

        // 直近の既知の位置で、すぐに1回送信できるようにする
        for (String provider : providers) {
            try {
                Location last = locationManager.getLastKnownLocation(provider);
                if (last != null) {
                    handleNewLocation(last);
                }
            } catch (SecurityException | IllegalArgumentException ignored) {}
        }

        workerHandler.postDelayed(heartbeat, HEARTBEAT_INTERVAL_MS);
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
        if (locationManager != null) {
            try {
                locationManager.removeUpdates(locationListener);
            } catch (Exception ignored) {}
        }
        locationUpdatesStarted = false;
    }

    /** workerThread 上で呼ばれる（getLastKnownLocation 経由の初回のみメインスレッド） */
    private void handleNewLocation(final Location location) {
        if (Thread.currentThread() != workerThread) {
            Handler handler = workerHandler;
            if (handler != null) {
                handler.post(() -> handleNewLocation(location));
            }
            return;
        }
        if (isBetterLocation(location, bestLocation)) {
            bestLocation = location;
        }
        lastLocation = bestLocation;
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
        if (System.currentTimeMillis() - location.getTime() > MAX_LOCATION_AGE_MS) {
            return;
        }
        // Vue側が直近で送信できていれば、二重に送らない
        // （バックグラウンドでWebViewが止まっている間や、タスクキル後・端末起動後はこちらが送る）
        if (nowElapsed - lastWebSentElapsed < WEB_SENT_GRACE_MS) {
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
