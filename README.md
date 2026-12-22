# Nomad Pulse

位置情報を記録・共有するAndroidアプリ

<img src="./public/icon.png" width="256px" alt="アイコン">

[最新版APKダウンロード](https://raw.githubusercontent.com/jikantoki/Nomad-Pulse/refs/heads/main/app-release.apk)
[Google Playストア](https://play.google.com/store/apps/details?id=xyz.enoki.nomadpulse&hl=ja)

---

## このプロジェクトについて

Nomad Pulse は、GPS位置情報をバックグラウンドで継続的に記録し、フレンドと現在地を共有できるAndroidアプリです。  
Vue 3 + Capacitor で構築されたハイブリッドアプリで、PHPバックエンドとMySQL DBを組み合わせて動作します。

### 主な機能

- バックグラウンドでの継続的な位置情報取得（フォアグラウンドサービス）
- フレンドリスト・フレンド申請
- フレンドとのリアルタイム位置情報共有（地図表示）
- QRコードによるユーザー検索・フレンド追加
- プッシュ通知
- メールアドレス認証付きアカウント登録・ログイン
- プロフィール設定

---

## 技術スタック

| 領域 | 技術 |
| --- | --- |
| フロントエンド | Vue 3 + TypeScript + Vite + Vuetify 3 |
| モバイル | Capacitor 8（Android） |
| 地図 | Leaflet（@vue-leaflet/vue-leaflet） |
| 状態管理 | Pinia |
| バックエンド | PHP |
| データベース | MySQL |
| プッシュ通知 | Web Push / Firebase Cloud Messaging |

---

## ファイル構成

```
Nomad-Pulse/
├── src/                        # Vue フロントエンドソース
│   ├── pages/                  # ページコンポーネント（ファイルベースルーティング）
│   │   ├── index.vue           # ホーム（地図表示）
│   │   ├── login.vue           # ログイン
│   │   ├── registar.vue        # アカウント登録
│   │   ├── friendlist.vue      # フレンドリスト
│   │   ├── qrcode.vue          # QRコード表示・読み取り
│   │   ├── about.vue           # アプリについて
│   │   ├── terms.vue           # 利用規約
│   │   ├── tutorial.vue        # チュートリアル
│   │   ├── password_reset.vue  # パスワードリセット
│   │   ├── settings/           # 設定ページ群
│   │   └── user/               # ユーザープロフィールページ
│   ├── components/             # 共通コンポーネント
│   ├── stores/                 # Pinia ストア
│   ├── js/                     # ユーティリティ・API関数
│   ├── mixins/                 # Vue ミックスイン
│   ├── styles/                 # SCSS スタイル
│   └── plugins/                # Vuetify等プラグイン設定
├── android/                    # Capacitor Androidネイティブコード
│   └── app/src/main/java/xyz/enoki/nomadpulse/
│       ├── MainActivity.java               # アプリエントリポイント
│       ├── LocationForegroundService.java  # バックグラウンド位置情報サービス
│       ├── ServiceRestartReceiver.java     # サービス再起動ブロードキャストレシーバー
│       └── PermissionUtils.java            # 権限チェックユーティリティ
├── php/                        # PHP APIサーバー
│   ├── createAccount.php       # アカウント登録
│   ├── loginAccount.php        # ログイン
│   ├── updateGeoLocation.php   # 位置情報更新
│   ├── getMyFriendList.php     # フレンドリスト取得
│   ├── friendRequest.php       # フレンド申請
│   ├── getProfile.php          # プロフィール取得
│   ├── updateProfile.php       # プロフィール更新
│   ├── sendPushForAccount.php  # プッシュ通知送信
│   └── ...
├── public/                     # 静的ファイル（アイコン等）
├── runners/                    # Capacitor バックグラウンドランナー
├── database.sql                # MySQL スキーマ
├── capacitor.config.ts         # Capacitor設定
└── vite.config.mts             # Vite設定
```

---

## セットアップ

このアプリは **フロントエンド（Vite）** と **PHPバックエンド** の2つのサーバーが必要です。

### 前提条件

- Node.js + yarn
- PHP + Composer
- MySQL
- Android Studio（Androidビルド時）

### 1. フロントエンドのセットアップ

```shell
# リポジトリをクローン後
yarn install
```

#### 環境変数の設定

ルートに `.env` ファイルを作成し、以下を記述（クォーテーション不要）：

```env
VUE_APP_API_ID=default
VUE_APP_API_TOKEN=PHPサーバーで発行するアクセストークン
VUE_APP_API_ACCESSKEY=PHPサーバーで発行するアクセスキー
VUE_APP_API_HOST=APIサーバーのURL（本番: https://api-nomadpulse.enoki.xyz。旧 https://api.nomadpulse.enoki.xyz は2026-12-22のCloudflare移行で2階層サブドメインの証明書が効かなくなり使用不可）

VUE_APP_WEBPUSH_PUBLICKEY=WebPush用パブリックキー
VUE_APP_WEBPUSH_PRIVATEKEY=WebPush用プライベートキー
```

WebPush用の鍵はこちらで生成できます: <https://web-push-codelab.glitch.me/>

### 2. PHPサーバーのセットアップ

レンタルサーバーや自前のPHP環境を用意し、`php/` ディレクトリをドキュメントルートに配置します。

```shell
composer install
```

#### PHPの設定ファイル（`/env.php`）

リポジトリルート直下（PHPサーバー側）に `env.php` を作成し、以下を記述：

```php
<?php
define('DIRECTORY_NAME', '/プロジェクトルートのディレクトリ名');

define('VUE_APP_WebPush_PublicKey', 'パブリックキー');
define('VUE_APP_WebPush_PrivateKey', 'プライベートキー');
define('WebPush_URL', 'プッシュ通知を使うドメイン');
define('WebPush_icon', 'プッシュ通知アイコンURL');
define('Default_user_icon', 'デフォルトユーザーアイコンURL');

define('MySQL_Host', 'MySQLサーバー');
define('MySQL_DBName', 'DB名');
define('MySQL_User', 'DB操作ユーザー名');
define('MySQL_Password', 'DBパスワード');

define('SMTP_Name', '送信者名');
define('SMTP_Username', 'SMTPユーザー名');
define('SMTP_Mailaddress', '送信メールアドレス');
define('SMTP_Password', 'SMTPパスワード');
define('SMTP_Server', 'SMTPサーバー');
define('SMTP_Port', 587);
```

#### .htaccessの設定例

```htaccess
<IfModule mod_rewrite.c>
RewriteEngine on
RewriteBase /
RewriteRule ^$ nomad-pulse/php/ [L]
RewriteCond %{REQUEST_FILENAME} !-f
RewriteCond %{REQUEST_FILENAME} !-d
RewriteRule ^(.+)$ nomad-pulse/php/$1 [L]
</IfModule>
Header append Access-Control-Allow-Origin: "*"
Header append Access-Control-Allow-Headers: "*"
```

### 3. MySQLのセットアップ

`database.sql` をMySQLにインポートします：

```shell
mysql -u ユーザー名 -p DB名 < database.sql
```

PHPMyAdminが使える環境であれば、GUIからインポートも可能です。

### 4. デフォルトAPIトークンの発行

このアプリは独自のアクセストークンでAPIを保護しています。初回セットアップ時に以下を実行してください：

1. PHPサーバーの `/makeApiForAdmin.php` にブラウザでアクセス
2. 表示されたトークン・キーをコピー
3. `.env` の `VUE_APP_API_TOKEN` / `VUE_APP_API_ACCESSKEY` に記述

> **注意**: トークンを紛失した場合は、MySQLの `api_list` テーブルの `secretId='default'` 行を削除し、再度 `/makeApiForAdmin.php` にアクセスしてリセットしてください。

---

## 開発コマンド

```shell
# 依存パッケージのインストール
yarn install

# 開発サーバー起動（http://localhost:9000）
yarn dev

# 本番ビルド
yarn build

# 型チェック
yarn type-check

# リント・自動修正
yarn lint

# Capacitor Android同期（ビルド後に実行）
npx cap sync android

# Android APKビルド
cd android && ./gradlew assembleDebug
```

---

## バックグラウンドサービスについて

このアプリはバックグラウンドでの継続的な位置情報取得のため、Androidネイティブのフォアグラウンドサービスを実装しています。

### 実装内容

| クラス | 役割 |
| --- | --- |
| `LocationForegroundService` | 位置情報の継続取得・永続通知の表示 |
| `TimelinePointQueue` | アプリが止まっている間の位置をタイムライン用に溜めるキュー |
| `ServiceRestartReceiver` | タスクキル・デバイス再起動時のサービス自動再起動 |
| `MainActivity` | アプリ起動時のサービス開始・権限リクエスト |
| `PermissionUtils` | 位置情報権限チェックのユーティリティ |

### 省電力（適応間隔・変化駆動送信・送受信統合）

バックグラウンド通信を維持したまま消費電力を抑えるため、取得と送信の頻度を状態で切り替えます。追加の権限は使いません。

- **適応間隔**: 移動中はGPS 10秒／ネットワーク位置30秒で取得します。半径約25mの中に3分留まると静止と判定し、取得を5分間隔に落とします。移動再開は、静止中だけ登録する加速度センサー（1Hz・バッチ配信、バッチ不可の機種では使わない）と、5分ごとの定期位置確認（アンカーから50m離れたら再開）の二重構えで検知します
- **変化駆動送信**: 前回送信位置から25m以上動いた時だけ送り、動いていない間はheartbeat（移動中60秒・静止中5分）でのみ再送します。静止時の送信は最大120回/時から12回/時になります
- **前景の送受信統合**: 地図表示中は自分の位置送信と友達位置取得を1リクエスト（`getMyFriendList.php` に位置ヘッダーを付ける形）にまとめ、30秒間隔＋25m移動時の即時同期にします。画面が非表示の間は定期通信を止め、復帰時に即座に同期します。その間の送信はネイティブ側が担当します。サーバー側が未対応の場合は従来の `updateGeoLocation.php` へ自動でフォールバックします
- 友達リスト取得はJOINで1クエリ化し、位置保存は検証＋プリペアドステートメントに統一しています
- **他アプリの測位への相乗り**: `PASSIVE_PROVIDER` で他アプリやサービスが測位した位置を受け取ります。最後の記録が60秒以内・精度50m以内（移動中は15秒以内、または速度×経過時間が25m以内）の間は自前GPSの登録を解除し、ネットワーク位置だけ受け皿として残します。60秒途切れたら自前測位に戻ります。起動直後も、最後の記録が1分以内なら相乗りから始めます
- **開発者オプションで切替**: 設定＞開発者オプション＞位置情報の取得方法で「スマート（省電力、既定）」と「従来（毎回新規取得）」を選べます。従来はGPS 10秒／ネットワーク30秒の常時取得、5秒ごとの送信、10秒ごとの友達取得という旧挙動に戻ります。切替は再起動なしでネイティブ側にも反映されます

### セキュリティ

- DBアクセスは全てプリペアドステートメント化し、テーブル名・列名・演算子はホワイトリストで検証します。接続はリクエスト内で使い回します
- 友達承認はログイン認証必須で、自分宛ての申請中だけ承認できます。セットアップ用エンドポイント（`createTable.php`、`makeApiForAdmin.php`、`sendPushForMe.php`、未使用の `authAccount.php`）は削除しました
- 登録・ログイン・OTP発行・パスワードリセット・友達申請・プッシュ送信にレート制限（`rate_limit_list`）を付けています。共有APIシークレットはアプリ識別としてのみ扱い、防御はアカウント認証側に寄せています
- ログインOTPは10分有効・試行5回まで・使用後即無効化。パスワードリセット用トークンは別列で30分有効とし、変更時は既存アクセストークンを全て失効させます。乱数は全て暗号論的乱数です。パスワードは8文字以上に統一しました
- アクセストークンは180日で失効し、ログアウトでサーバー側も失効させます。新規トークンはsha256ハッシュ保存で照合を高速化しています（旧bcrypt保存分も照合可能）
- API応答から内部ID（secretId）と友達のIPアドレスを除外しました。申請方向は `isRequestFromMe` で伝えます
- プロフィール画像は実ファイル形式（PNG/JPEG）と5MB上限を中身で検証し、部分更新で既存項目を消しません。プロフィール文はHTMLとして解釈せずテキスト表示します
- プッシュ送信は友達成立済みの相手（と自分）だけに制限し、登録トークンは1ユーザー10件までです
- 想定外の例外は詳細を漏らさない定型JSONで返します

### デプロイ手順（2026-12-15の変更）

1. **先に** `database-migration-2026-12-15.sql` を実行する（OTP期限列とレート制限テーブルがないとログイン・登録が失敗します。発行済みの旧OTPは無効化されるので再発行してください。タイムライン・コイン用テーブルもこのマイグレーションに含まれます）
2. PHPをデプロイする（削除した4ファイルがサーバーに残っていたら消す）
3. アプリをビルド・配布する（友達リスト応答の `isRequestFromMe` 化はクライアントとサーバーの同時更新が前提です）

### タイムラインのDB化と移動距離コイン

タイムライン（滞在・移動の記録）はサーバーDB（`timeline_entry_list`）を正とし、端末の `timeline.json` はキャッシュ／オフライン用に残します。ログイン中は `php/syncTimeline.php` と同期し（構造変化時は即時、それ以外は30秒に1回へ間引き）、初回同期で既存のローカル分がそのままアップロードされて移行になります。ゲストは従来どおりローカルのみで、コインは貯まりません。エントリーIDは端末ID短縮＋種別＋開始時刻（例: `a1b2c3d4-move-<開始ms>`）で、複数端末でも衝突しません。端末IDは初回にUUIDを生成して端末内に永続化し、端末名（プラットフォーム／モデル名）も一緒に送ります。

コインは、タイムラインに記録された移動距離に対して **1km = 1コイン** を付与します。

- 距離はクライアント申告を信用せず、経路（path）からサーバーで再計算します。異常速度（250km/h超、または時刻が進んでいないのに距離がある）の区間と、1区間50km超の区間は数えません
- 1km未満の端数は累計距離に繰り越されます（例: 600m＋600mで1コイン）
- `coin_credit_list` にエントリーごとの「数えた距離の最大値」を残すため、再送・再アップロードで二重に増えません
- タイムラインを削除しても獲得済みコインは減りません（設定＞タイムラインの削除は端末とサーバーの両方から消し、付与済み距離と残高は残します）
- ログインボーナスとして、日本時間の日付で1日1回、その日最初にアプリを開いた時（最初の同期）に500コイン付与します。付与記録は `coin_login_bonus_list` に残り、二重付与はしません
- 残高は地図左上の表示からコインページ（`/coin`）で確認でき、貯め方・ボーナスの進捗・採用状況・招待コードの説明もそこにあります

#### 招待コード

全アカウントに8文字の招待コード（紛らわしい `0/O/1/I/L` は除外、`invite_code_list`）を持たせます。新規アカウントは作成時に、既存アカウントは初回取得時（`php/getInviteInfo.php`）に生成されます。金額は `php/functions/invite.php` の定数（`INVITE_BONUS_NEW` / `INVITE_BONUS_INVITER` / `INVITE_REWARD_DISTANCE_M`）で変更できます。

- 招待コードを使った側（新規側）は即時 **1,000コイン**。入力は登録画面（任意）か、登録から1ヶ月以内ならコインページから後からでも可能です。1アカウント1回だけ（`invite_list` の主キーで二重使用防止）、自分のコードは使えません
- 招待した側は、相手の採用済み累計移動距離が **10km** に到達した時点で **2,000コイン**。判定は `syncTimeline.php` のコイン再計算時で、`invite_list.rewardedAt` の更新により二重付与しません
- コインページに自分のコード（共有・コピー）、入力欄、招待した人の一覧（ユーザーID・登録日・累計距離・特典付与済みかどうか。secretIdは出しません）を表示します。コード試行にはユーザーごと・IPごとのレート制限があります

#### 走行距離ボーナスとマイルストーン・称号

判定はすべて `syncTimeline.php` のコイン再計算時（`php/functions/coinBonus.php`、金額は定数化）で、付与記録テーブルで二重付与を防ぎます。付与があった分は同期応答の `bonuses` に入ってトースト通知され、進捗は `bonusProgress` としてコインページに表示されます。日付はすべて日本時間です。

- **累計距離マイルストーン**（採用済み累計移動距離で判定、各1回だけ、`coin_milestone_list`）: 10kmで100、50kmで300、100kmで500、500kmで2,000、1,000kmで5,000、5,000kmで20,000、10,000kmで50,000コイン。以降は10,000kmごとに50,000コイン。既存ユーザーの初回同期では、過去に走った分が一括付与されます
- **日次ボーナス**（その日の採用距離、`coin_daily_bonus_list`）: 1日10km以上で+50、1日50km以上で+200コイン（大きい方のみ。10km達成後に同日50kmへ伸びたら差額+150を追加付与）。判定範囲は直近31日までで、それより古い日の分は付与しません
- **週間ボーナス**（`coin_weekly_bonus_list`）: 月曜開始の週で採用距離合計100km以上なら+500コイン/週。週の途中で達成したらその時点で付与します。判定範囲は日次と同じ直近31日分までです
- **連続記録ストリーク**（`coin_streak_bonus_list`）: 採用エントリーのある日が7日連続で+500、30日連続で+3,000コイン。ストリーク開始日をキーにするため、途切れて再達成すれば再付与されます。判定は直近の連続分のみで、過去のストリークは遡って付与しません。今日まだ記録が無くても、昨日まで続いていれば途切れていない扱いです
- **称号**（コイン付与なし）: 累計100km「ウォーカー」、1,000km「ノマド」、10,000km「レジェンド」。コインページに現在の称号と次の称号までの距離を表示します

複数端末でログインしている場合は、**一日単位で移動距離の多い方の端末のデータを採用**します。

- 日付はエントリー開始時刻の日本時間（Asia/Tokyo）で数え、深夜を跨ぐ移動は開始日に寄せます
- タイムライン表示とコインは採用端末の分だけが対象です。採用されなかった端末の記録もDBと端末内に保持され、その日の距離で逆転すれば採用が切り替わります（コイン累計は日ごとの最大値の総和なので、入れ替わりで減りません）
- 移動が無い日は記録時間の長い端末を採用し、同点は端末ID順で決定的に決めます
- 自端末が採用されていない日があることは、タイムライン画面の注記とコインページの採用状況一覧で分かります

### タイムラインの記録

タイムラインの記録自体はVue側で行い、`timeline.json` に保存します。アプリがバックグラウンドで止まっている間はWebViewのタイマーが動かないため、その間の位置はネイティブ側の `TimelinePointQueue`（`timeline-points.csv`）に時刻付きで溜めておき、Vue側が起動時・復帰時・タイムライン表示時に元の時刻のまま取り込んでから消します。記録は位置情報共有の設定（一時停止・時間制限・場所制限）とは無関係に行われます。精度が250mより悪い位置は、滞在・移動の判定を誤らせるため溜めません。

### 再起動メカニズム

- **START_STICKY**: システムがメモリ不足でサービスを終了した場合、自動再起動
- **AlarmManager**: タスクキル時に1秒後の再起動をスケジュール
- **BOOT_COMPLETED**: デバイス再起動時にサービスを自動開始

### 必要な権限

- `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_LOCATION`: フォアグラウンドサービス実行
- `ACCESS_FINE_LOCATION` / `ACCESS_BACKGROUND_LOCATION`: 位置情報取得
- `RECEIVE_BOOT_COMPLETED`: デバイス起動時の自動起動
- `SCHEDULE_EXACT_ALARM`: 正確なタイマーによる再起動スケジュール
- `POST_NOTIFICATIONS`: 通知表示（Android 13以降）

### 制限事項

- Android 13（API 33）以降では、通知ドロワーの「停止」ボタンでサービスを強制終了できます（システム仕様のため回避不可）
- 設定画面からの「強制停止」を行うとサービスは停止し、ユーザーが再度アプリを開くまで再起動しません

詳細は [`BACKGROUND_SERVICE.md`](./BACKGROUND_SERVICE.md) および [`IMPLEMENTATION_JAPANESE.md`](./IMPLEMENTATION_JAPANESE.md) を参照してください。

---

## トラブルシューティング

### Androidビルドエラーが出る

```shell
cd android && ./gradlew clean
npx cap sync android
cd android && ./gradlew assembleDebug
```

### PHPサーバーに接続できない

- `env.php` の `MySQL_Host` や `SMTP_*` 設定を確認
- `composer install` を実行済みか確認

### 開発サーバーが起動しない

```shell
yarn install
yarn dev
```

ポートが競合している場合は `vite.config.mts` の `server.port` を変更してください（デフォルト: 9000）。
