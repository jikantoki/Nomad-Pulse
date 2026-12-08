package xyz.enoki.nomadpulse;

import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import com.getcapacitor.BridgeActivity;
import java.util.concurrent.atomic.AtomicInteger;

public class MainActivity extends BridgeActivity {
    /** 生きている MainActivity の数（WebView が動いていて Vue 側が送信しているかの判定に使う） */
    private static final AtomicInteger aliveCount = new AtomicInteger(0);

    /** アプリ画面（WebView）が生きているか */
    public static boolean isAlive() {
        return aliveCount.get() > 0;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // 自作プラグインは super.onCreate より前に登録する
        registerPlugin(NomadPulseNativePlugin.class);
        super.onCreate(savedInstanceState);
        aliveCount.incrementAndGet();
        fitWebViewToSystemBars();
    }

    /**
     * Android 15以上（Edge-to-Edge強制）で、WebViewをステータスバーとナビゲーションバーの間に収める
     * <p>
     * WebView側（CSS）でマージンを取ると機種ごとに挙動が違うため、ネイティブ側で WebView の外側に
     * マージンを付ける。これで CSS は 100dvh・マージンなしで、どの機種でも表示領域にぴったり収まる。
     * Android 14以前はもともと WebView がバーの間に配置されるので何もしない。
     * キーボード表示中は、キーボードの高さぶん下を空ける。
     * </p>
     */
    private void fitWebViewToSystemBars() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM || getBridge() == null) {
            return;
        }
        View container = (View) getBridge().getWebView().getParent();
        ViewCompat.setOnApplyWindowInsetsListener(container, (v, insets) -> {
            Insets bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout()
            );
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
            lp.leftMargin = bars.left;
            lp.topMargin = bars.top;
            lp.rightMargin = bars.right;
            lp.bottomMargin = Math.max(bars.bottom, ime.bottom);
            v.setLayoutParams(lp);
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.requestApplyInsets(container);
    }

    @Override
    public void onResume() {
        super.onResume();
        // 画面に出ている間は起動制限がないので、ここでサービスを起動しておく
        // （権限ダイアログで許可した直後に戻ってきた場合もここで起動される）
        LocationForegroundService.start(this, false);
    }

    @Override
    public void onDestroy() {
        aliveCount.decrementAndGet();
        super.onDestroy();
        // サービスは止めない（タスクキル後はサービスが位置情報を送信する）
    }
}
