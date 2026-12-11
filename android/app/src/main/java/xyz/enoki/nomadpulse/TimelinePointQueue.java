package xyz.enoki.nomadpulse;

import android.content.Context;
import android.location.Location;
import android.util.Log;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * タイムライン用に、ネイティブ側で取得した位置を溜めておくキュー
 * <p>
 * タイムライン本体（timeline.json）は Vue 側が管理しているが、アプリが
 * バックグラウンドで止まっている間は WebView のタイマーが動かず記録できない。
 * その間の位置をここに時刻付きで溜めておき、Vue 側が次に動いたときに
 * 元の時刻のまま取り込んで、取り込んだ分だけ消す。
 * </p>
 * <p>
 * 形式は1行1点の CSV（時刻ms,緯度,経度）。ファイルはアプリ専用の
 * files ディレクトリに置く。
 * </p>
 */
final class TimelinePointQueue {
    private static final String TAG = "NomadPulseTimeline";
    private static final String FILE_NAME = "timeline-points.csv";

    /** 止まっていてもこの間隔では1点残す（滞在の継続を判定できるように） */
    private static final long MIN_INTERVAL_MS = 60_000L;
    /** 動いているときは、この距離以上動いてこの時間が経っていれば残す */
    private static final long MOVING_MIN_INTERVAL_MS = 10_000L;
    private static final float MOVING_MIN_DISTANCE_M = 25f;
    /** これより精度の悪い位置は、滞在・移動の判定を誤らせるので残さない */
    private static final float MAX_ACCURACY_M = 250f;
    /** キューがこれを超えたら古い分を切り捨てる（取り込まれないまま溜まり続ける場合の上限） */
    private static final long MAX_FILE_BYTES = 4L * 1024 * 1024;

    /** ファイルの読み書きを直列化する（サービスとプラグインの両方から触るため） */
    private static final Object LOCK = new Object();

    // 以下は LOCK の中でだけ読み書きする。プロセスが再起動したらリセットされ、
    // 最初の1点は必ず残る（記録の再開地点になる）
    private static long lastRecordedTime = 0;
    private static double lastRecordedLat = 0;
    private static double lastRecordedLng = 0;

    private TimelinePointQueue() {}

    /** キューに溜まった1点 */
    static final class Point {
        final long time;
        final double lat;
        final double lng;

        Point(long time, double lat, double lng) {
            this.time = time;
            this.lat = lat;
            this.lng = lng;
        }
    }

    /**
     * 位置をキューに残す（間引きの条件を満たさなければ何もしない）
     * <p>
     * 位置情報共有の設定（共有の一時停止・時間制限・場所制限）とは無関係に残す。
     * タイムラインは自分の記録なので、共有を止めていても記録は続ける。
     * </p>
     */
    static void record(Context context, Location location) {
        if (location == null) {
            return;
        }
        long time = location.getTime();
        if (time <= 0) {
            return;
        }
        if (location.hasAccuracy() && location.getAccuracy() > MAX_ACCURACY_M) {
            return;
        }
        synchronized (LOCK) {
            if (lastRecordedTime != 0) {
                long dt = time - lastRecordedTime;
                if (dt <= 0) {
                    // 時刻が巻き戻った位置（古い既知の位置など）は残さない
                    return;
                }
                if (dt < MIN_INTERVAL_MS) {
                    float[] distance = new float[1];
                    Location.distanceBetween(
                        lastRecordedLat, lastRecordedLng,
                        location.getLatitude(), location.getLongitude(),
                        distance
                    );
                    if (dt < MOVING_MIN_INTERVAL_MS || distance[0] < MOVING_MIN_DISTANCE_M) {
                        return;
                    }
                }
            }
            File file = new File(context.getFilesDir(), FILE_NAME);
            try (BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(
                new FileOutputStream(file, true), StandardCharsets.UTF_8))) {
                writer.write(String.format(
                    Locale.US, "%d,%.7f,%.7f%n",
                    time, location.getLatitude(), location.getLongitude()
                ));
            } catch (Exception e) {
                Log.w(TAG, "タイムライン用の位置を保存できませんでした", e);
                return;
            }
            lastRecordedTime = time;
            lastRecordedLat = location.getLatitude();
            lastRecordedLng = location.getLongitude();
            trimIfTooLarge(file);
        }
    }

    /** 溜まっている点を古い順に返す（消さない。取り込んだら {@link #clearUpTo} で消す） */
    static List<Point> peek(Context context) {
        synchronized (LOCK) {
            return readAll(new File(context.getFilesDir(), FILE_NAME));
        }
    }

    /** 指定時刻までの点を取り込み済みとして消す */
    static void clearUpTo(Context context, long upToTime) {
        synchronized (LOCK) {
            File file = new File(context.getFilesDir(), FILE_NAME);
            List<Point> points = readAll(file);
            List<Point> remaining = new ArrayList<>();
            for (Point point : points) {
                if (point.time > upToTime) {
                    remaining.add(point);
                }
            }
            if (remaining.size() == points.size()) {
                return;
            }
            writeAll(file, remaining);
        }
    }

    private static List<Point> readAll(File file) {
        List<Point> points = new ArrayList<>();
        if (!file.exists()) {
            return points;
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
            new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] parts = line.split(",");
                if (parts.length != 3) {
                    continue;
                }
                try {
                    points.add(new Point(
                        Long.parseLong(parts[0].trim()),
                        Double.parseDouble(parts[1].trim()),
                        Double.parseDouble(parts[2].trim())
                    ));
                } catch (NumberFormatException ignored) {
                    // 壊れた行は読み飛ばす
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "タイムライン用の位置を読み込めませんでした", e);
        }
        return points;
    }

    private static void writeAll(File file, List<Point> points) {
        try (BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(
            new FileOutputStream(file, false), StandardCharsets.UTF_8))) {
            for (Point point : points) {
                writer.write(String.format(Locale.US, "%d,%.7f,%.7f%n", point.time, point.lat, point.lng));
            }
        } catch (Exception e) {
            Log.w(TAG, "タイムライン用の位置を書き直せませんでした", e);
        }
    }

    /** LOCK の中で呼ぶ。大きくなりすぎたら新しい半分だけ残す */
    private static void trimIfTooLarge(File file) {
        if (file.length() <= MAX_FILE_BYTES) {
            return;
        }
        List<Point> points = readAll(file);
        writeAll(file, points.subList(points.size() / 2, points.size()));
    }
}
