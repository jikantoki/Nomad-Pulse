package xyz.enoki.nomadpulse;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 端末起動時・アプリ更新時・サービス終了時に、位置情報サービスを起動し直すレシーバー
 * <p>
 * アプリを一度も開いていなくても位置情報を送信できるようにするためのもの。
 * いずれもアプリが画面に出ていない状態からの起動になるため、
 * 位置情報の「常に許可」がない場合は起動しない（{@link LocationForegroundService#start}）。
 * </p>
 */
public class ServiceRestartReceiver extends BroadcastReceiver {
    /** 一部の機種（HTC・Xiaomiなど）が送る高速起動完了のアクション */
    private static final String ACTION_QUICKBOOT_POWERON = "android.intent.action.QUICKBOOT_POWERON";
    private static final String ACTION_HTC_QUICKBOOT_POWERON = "com.htc.intent.action.QUICKBOOT_POWERON";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) {
            return;
        }

        String action = intent.getAction();
        if (action == null) {
            return;
        }

        switch (action) {
            case Intent.ACTION_BOOT_COMPLETED:
            case Intent.ACTION_MY_PACKAGE_REPLACED:
            case ACTION_QUICKBOOT_POWERON:
            case ACTION_HTC_QUICKBOOT_POWERON:
                // システムからのアクションなので、そのまま処理してよい
                LocationForegroundService.start(context, true);
                break;
            case LocationForegroundService.ACTION_RESTART_SERVICE:
                // 独自アクションは自分のパッケージから送られたものだけ処理する
                if (context.getPackageName().equals(intent.getPackage())
                    || intent.getComponent() != null
                    && context.getPackageName().equals(intent.getComponent().getPackageName())) {
                    LocationForegroundService.start(context, true);
                }
                break;
            default:
                break;
        }
    }
}
