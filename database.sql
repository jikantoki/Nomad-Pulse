-- phpMyAdmin SQL Dump
-- version 5.2.1-1.el7.remi
-- https://www.phpmyadmin.net/
--
-- ホスト: localhost
-- 生成日時: 2026 年 2 月 22 日 06:17
-- サーバのバージョン： 5.7.44-log
-- PHP のバージョン: 7.4.33

SET SQL_MODE = "NO_AUTO_VALUE_ON_ZERO";
START TRANSACTION;
SET time_zone = "+00:00";


/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!40101 SET NAMES utf8mb4 */;

-- --------------------------------------------------------

--
-- テーブルの構造 `api_list`
--

CREATE TABLE `api_list` (
  `secretId` varchar(64) NOT NULL COMMENT 'APIの内部処理用ID',
  `apiId` varchar(255) NOT NULL COMMENT '実際に使われるID',
  `apiToken` text NOT NULL COMMENT '暗号化していないト－クン',
  `apiAccessKey` text NOT NULL COMMENT 'ハッシュ化されたアクセスキー'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='API管理用';

-- --------------------------------------------------------

--
-- テーブルの構造 `api_listForView`
--

CREATE TABLE `api_listForView` (
  `secretId` varchar(64) NOT NULL COMMENT '内部処理用ID',
  `apiName` text NOT NULL COMMENT 'APIの名前',
  `apiAuthor` text COMMENT 'APIの管理者名',
  `apiURL` text COMMENT 'API製作者が誘導に使う用URL'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='api_listの表示に関する部分';

-- --------------------------------------------------------

--
-- テーブルの構造 `follow_list`
--

CREATE TABLE `follow_list` (
  `followId` varchar(64) NOT NULL COMMENT '友達登録関係識別用ランダムID',
  `fromUserId` varchar(64) NOT NULL COMMENT '申請元のランダムユーザーID',
  `toUserId` varchar(64) NOT NULL COMMENT '申請先のランダムユーザーID',
  `unixtime` int(11) NOT NULL COMMENT 'フォローした時間unixtime',
  `status` text NOT NULL COMMENT '承認中or友達登録完了などの情報'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- --------------------------------------------------------

--
-- テーブルの構造 `location_list`
--

CREATE TABLE `location_list` (
  `secretId` varchar(64) NOT NULL COMMENT '内部処理用ユーザーID',
  `lat` double NOT NULL COMMENT '緯度',
  `lng` double NOT NULL COMMENT '経度',
  `unixtime` int(11) NOT NULL COMMENT '取得した時間unixtime',
  `ipAddress` text NOT NULL COMMENT '取得元のIPアドレス',
  `batteryLevel` int(11) DEFAULT NULL COMMENT '取得時のバッテリー残量',
  `batteryCharging` tinyint(1) DEFAULT NULL COMMENT '取得時に充電中だったか？'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='位置情報リスト';

-- --------------------------------------------------------

--
-- テーブルの構造 `mail_list`
--

CREATE TABLE `mail_list` (
  `secretId` varchar(64) NOT NULL COMMENT '内部処理用ID',
  `mailAddress` text NOT NULL COMMENT 'メアド',
  `mailAddressStatus` text COMMENT 'メアドの有効確認とか'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='メアドのリスト';

-- --------------------------------------------------------

--
-- テーブルの構造 `push_token_list`
--

CREATE TABLE `push_token_list` (
  `pushId` varchar(64) NOT NULL COMMENT 'プッシュ通知管理用ユニークID',
  `secretId` varchar(64) DEFAULT NULL COMMENT 'ユーザー特定用ID',
  `push_endPoint` text NOT NULL,
  `push_publicKey` text NOT NULL,
  `push_authToken` text NOT NULL,
  `createdAt` int(11) NOT NULL COMMENT '作られた時間のunixtime'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- --------------------------------------------------------

--
-- テーブルの構造 `user_accesstoken_list`
--

CREATE TABLE `user_accesstoken_list` (
  `tokenId` varchar(64) NOT NULL COMMENT 'トークン管理用ID',
  `secretId` varchar(64) NOT NULL COMMENT '内部処理用ID',
  `token` text NOT NULL COMMENT 'アクセストークン',
  `createdAt` int(11) NOT NULL COMMENT 'トークン発行時間unixtime',
  `retryCount` int(11) DEFAULT NULL COMMENT 'リトライした回数',
  `lockedAt` int(11) DEFAULT NULL COMMENT 'リトライ失敗につきロックをしたUNIXTIME'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- --------------------------------------------------------

--
-- テーブルの構造 `user_list`
--

CREATE TABLE `user_list` (
  `secretId` varchar(64) NOT NULL COMMENT '内部処理用ID',
  `userId` varchar(64) NOT NULL COMMENT '表示用ID',
  `createdAt` int(11) NOT NULL COMMENT '登録時間のunixtime',
  `status` text COMMENT 'ユーザーステータス'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- --------------------------------------------------------

--
-- テーブルの構造 `user_mail_list`
--

CREATE TABLE `user_mail_list` (
  `secretId` varchar(64) NOT NULL COMMENT '内部処理用ID',
  `mailAddress` varchar(255) NOT NULL COMMENT 'メアド',
  `status` text NOT NULL COMMENT 'メアドの有効状態',
  `token` text COMMENT 'ワンタイムトークン'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='ユーザーのメールアドレスを保存';

-- --------------------------------------------------------
--
-- テーブルの構造 `timeline_entry_list`
-- タイムライン（滞在・移動）の正データ。entryId はクライアントが
-- 種別＋開始時刻から決定的に作る（stay-<start> / move-<start>）
--

CREATE TABLE IF NOT EXISTS `timeline_entry_list` (
  `secretId` varchar(64) NOT NULL COMMENT '内部処理用ユーザーID',
  `entryId` varchar(40) NOT NULL COMMENT 'エントリーID（<端末ID短縮>-stay-<開始ms> / <端末ID短縮>-move-<開始ms>）',
  `deviceId` varchar(64) NOT NULL DEFAULT '' COMMENT '記録した端末のID（UUID）',
  `deviceName` varchar(100) DEFAULT NULL COMMENT '記録した端末の名前（プラットフォーム/モデル名）',
  `type` varchar(8) NOT NULL COMMENT 'stay（滞在）または move（移動）',
  `lat` double NOT NULL COMMENT '緯度（滞在は中心、移動は最後の地点）',
  `lng` double NOT NULL COMMENT '経度',
  `startAt` bigint(20) NOT NULL COMMENT '開始時刻（epochミリ秒）',
  `endAt` bigint(20) NOT NULL COMMENT '終了時刻（epochミリ秒）',
  `samples` int(11) NOT NULL DEFAULT 1 COMMENT '滞在は中心の平均サンプル数、移動は経路の点数',
  `address` varchar(500) DEFAULT NULL COMMENT '住所（滞在のみ、調べたときだけ）',
  `path` longtext COMMENT '移動経路JSON [[緯度,経度,時刻ms],...]（移動のみ）',
  `distanceM` bigint(20) NOT NULL DEFAULT 0 COMMENT 'サーバーで再計算した有効移動距離（メートル）',
  `updatedAt` int(11) NOT NULL COMMENT '最終更新unixtime（同期の差分取得用）',
  PRIMARY KEY (`secretId`, `entryId`),
  KEY `secretStart` (`secretId`, `startAt`),
  KEY `secretUpdated` (`secretId`, `updatedAt`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='タイムラインのエントリー（DBが正、端末はキャッシュ）';

-- --------------------------------------------------------
--
-- テーブルの構造 `coin_wallet`
-- 移動距離コインの財布。1km=1コイン、端数は totalDistanceM に繰り越す
--

CREATE TABLE IF NOT EXISTS `coin_wallet` (
  `secretId` varchar(64) NOT NULL COMMENT '内部処理用ユーザーID',
  `balance` bigint(20) NOT NULL DEFAULT 0 COMMENT '使えるコイン残高',
  `earnedCoins` bigint(20) NOT NULL DEFAULT 0 COMMENT '移動距離でこれまでに獲得した累計コイン',
  `totalDistanceM` bigint(20) NOT NULL DEFAULT 0 COMMENT 'コイン計算の対象になった累計有効距離（メートル）',
  `updatedAt` int(11) NOT NULL COMMENT '最終更新unixtime',
  PRIMARY KEY (`secretId`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='移動距離コインの財布';

-- --------------------------------------------------------
--
-- テーブルの構造 `coin_credit_list`
-- エントリーごとに「どこまで距離を数えたか」。タイムラインを削除しても
-- ここは残し、同じ移動を再アップロードしても二重にコインが増えないようにする
--

CREATE TABLE IF NOT EXISTS `coin_credit_list` (
  `secretId` varchar(64) NOT NULL COMMENT '内部処理用ユーザーID',
  `entryId` varchar(40) NOT NULL COMMENT 'エントリーID（<端末ID短縮>-move-<開始ms>）',
  `deviceId` varchar(64) NOT NULL DEFAULT '' COMMENT '記録した端末のID（UUID）',
  `startAt` bigint(20) NOT NULL DEFAULT 0 COMMENT '移動の開始時刻（epochミリ秒。日単位の端末採用判定用）',
  `creditedMeters` bigint(20) NOT NULL DEFAULT 0 COMMENT 'このエントリーで数えた有効距離の最大値（メートル）',
  PRIMARY KEY (`secretId`, `entryId`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='コイン付与済み距離（二重付与防止）';
-- --------------------------------------------------------
--
-- テーブルの構造 `coin_login_bonus_list`
-- ログインボーナスの付与記録（日本時間の日付で1日1回、500コイン）
--

CREATE TABLE IF NOT EXISTS `coin_login_bonus_list` (
  `secretId` varchar(64) NOT NULL COMMENT '内部処理用ユーザーID',
  `bonusDate` date NOT NULL COMMENT '付与対象日（Asia/Tokyoの日付）',
  `coins` bigint(20) NOT NULL DEFAULT 500 COMMENT '付与したコイン数',
  `createdAt` int(11) NOT NULL COMMENT '付与した時間unixtime',
  PRIMARY KEY (`secretId`, `bonusDate`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='ログインボーナス付与記録（二重付与防止・履歴）';


-- --------------------------------------------------------
-- --------------------------------------------------------
--
-- テーブルの構造 `invite_code_list`
-- 全アカウントの招待コード（8文字、紛らわしい 0/O/1/I/L は除く）
-- 新規アカウントは作成時、既存アカウントは初回取得時に生成する
--

CREATE TABLE IF NOT EXISTS `invite_code_list` (
  `secretId` varchar(64) NOT NULL COMMENT '内部処理用ユーザーID',
  `code` varchar(8) NOT NULL COMMENT '招待コード（8文字）',
  `createdAt` int(11) NOT NULL COMMENT '生成時間unixtime',
  PRIMARY KEY (`secretId`),
  UNIQUE KEY `code` (`code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='招待コード';

-- --------------------------------------------------------
--
-- テーブルの構造 `invite_list`
-- 招待コードの使用記録。1アカウント1回だけ（主キー）で二重使用を防ぐ。
-- 使った側は即時1,000コイン、招待した側は相手の累計移動距離10km到達で2,000コイン
--

CREATE TABLE IF NOT EXISTS `invite_list` (
  `inviteeSecretId` varchar(64) NOT NULL COMMENT '招待コードを使った側（新規側）',
  `inviterSecretId` varchar(64) NOT NULL COMMENT '招待した側',
  `code` varchar(8) NOT NULL COMMENT '使われた招待コード',
  `createdAt` int(11) NOT NULL COMMENT '使った時間unixtime',
  `rewardedAt` int(11) DEFAULT NULL COMMENT '招待した側へ特典を付与した時間unixtime（未付与はNULL）',
  PRIMARY KEY (`inviteeSecretId`),
  KEY `inviter` (`inviterSecretId`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='招待コード使用記録・特典付与記録';

-- --------------------------------------------------------
--
-- テーブルの構造 `coin_milestone_list`
-- 累計移動距離マイルストーンの付与記録（各マイルストーン1回だけ）
--

CREATE TABLE IF NOT EXISTS `coin_milestone_list` (
  `secretId` varchar(64) NOT NULL COMMENT '内部処理用ユーザーID',
  `milestoneKm` bigint(20) NOT NULL COMMENT 'マイルストーン距離（km）',
  `coins` bigint(20) NOT NULL COMMENT '付与したコイン数',
  `createdAt` int(11) NOT NULL COMMENT '付与した時間unixtime',
  PRIMARY KEY (`secretId`, `milestoneKm`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='累計距離マイルストーン付与記録';

-- --------------------------------------------------------
--
-- テーブルの構造 `coin_daily_bonus_list`
-- 日次ボーナス付与記録（日本時間の日単位。その日の採用距離で判定し、
-- 上位ティアへ伸びたら差額を追加付与する）
--

CREATE TABLE IF NOT EXISTS `coin_daily_bonus_list` (
  `secretId` varchar(64) NOT NULL COMMENT '内部処理用ユーザーID',
  `bonusDate` date NOT NULL COMMENT '対象日（Asia/Tokyoの日付）',
  `tier` int(11) NOT NULL DEFAULT 0 COMMENT '達成ティア（1=10km、2=50km）',
  `coins` bigint(20) NOT NULL DEFAULT 0 COMMENT 'その日に付与済みのコイン合計',
  `createdAt` int(11) NOT NULL COMMENT '最初に付与した時間unixtime',
  `updatedAt` int(11) NOT NULL COMMENT '最後に付与した時間unixtime',
  PRIMARY KEY (`secretId`, `bonusDate`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='日次距離ボーナス付与記録';

-- --------------------------------------------------------
--
-- テーブルの構造 `coin_weekly_bonus_list`
-- 週間ボーナス付与記録（日本時間・月曜開始の週で採用距離100km以上なら500コイン）
--

CREATE TABLE IF NOT EXISTS `coin_weekly_bonus_list` (
  `secretId` varchar(64) NOT NULL COMMENT '内部処理用ユーザーID',
  `weekStart` date NOT NULL COMMENT '週の開始日（月曜、Asia/Tokyoの日付）',
  `coins` bigint(20) NOT NULL COMMENT '付与したコイン数',
  `createdAt` int(11) NOT NULL COMMENT '付与した時間unixtime',
  PRIMARY KEY (`secretId`, `weekStart`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='週間距離ボーナス付与記録';

-- --------------------------------------------------------
--
-- テーブルの構造 `coin_streak_bonus_list`
-- 連続記録ストリークボーナス付与記録（7日連続500 / 30日連続3,000。
-- ストリーク開始日をキーにし、途切れて再達成したら再付与される）
--

CREATE TABLE IF NOT EXISTS `coin_streak_bonus_list` (
  `secretId` varchar(64) NOT NULL COMMENT '内部処理用ユーザーID',
  `streakStart` date NOT NULL COMMENT '連続記録の開始日（Asia/Tokyoの日付）',
  `days` int(11) NOT NULL COMMENT '到達した連続日数（7または30）',
  `coins` bigint(20) NOT NULL COMMENT '付与したコイン数',
  `createdAt` int(11) NOT NULL COMMENT '付与した時間unixtime',
  PRIMARY KEY (`secretId`, `streakStart`, `days`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='連続記録ストリークボーナス付与記録';


--
-- ビュー用の代替構造 `USER_MAIL_VIEW`
-- (実際のビューを参照するには下にあります)
--
CREATE TABLE `USER_MAIL_VIEW` (
`secretId` varchar(64)
,`userId` varchar(64)
,`createdAt` int(11)
,`status` text
,`mailAddress` text
,`mailStatus` text
,`mailToken` text
);

-- --------------------------------------------------------

--
-- テーブルの構造 `user_profile_list`
--

CREATE TABLE `user_profile_list` (
  `secretId` varchar(64) NOT NULL COMMENT '内部処理用ID',
  `icon` text COMMENT 'アイコンのURL',
  `coverImg` text COMMENT 'カバー画像のURL',
  `name` text COMMENT 'ユーザー名',
  `message` text COMMENT 'ステータスメッセージ'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- --------------------------------------------------------

--
-- ビュー用の代替構造 `USER_PROFILE_VIEW`
-- (実際のビューを参照するには下にあります)
--
CREATE TABLE `USER_PROFILE_VIEW` (
`secretId` varchar(64)
,`userId` varchar(64)
,`createdAt` int(11)
,`status` text
,`icon` text
,`coverImg` text
,`name` text
,`message` text
);

-- --------------------------------------------------------

--
-- テーブルの構造 `user_secret_list`
--

CREATE TABLE `user_secret_list` (
  `secretId` varchar(64) NOT NULL COMMENT '内部処理用ID',
  `password` text NOT NULL COMMENT 'ハッシュされたパスワード',
  `otp` text COMMENT 'ログイン用ワンタイムトークン（ハッシュ）',
  `otpExpiresAt` int(11) DEFAULT NULL COMMENT 'ログインOTPの有効期限unixtime',
  `otpRetryCount` int(11) NOT NULL DEFAULT 0 COMMENT 'ログインOTPの試行回数',
  `resetOtp` text COMMENT 'パスワードリセット用トークン（ハッシュ）',
  `resetOtpExpiresAt` int(11) DEFAULT NULL COMMENT 'リセット用トークンの有効期限unixtime',
  `resetOtpRetryCount` int(11) NOT NULL DEFAULT 0 COMMENT 'リセット用トークンの試行回数'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- --------------------------------------------------------
--
-- テーブルの構造 `rate_limit_list`
--

CREATE TABLE `rate_limit_list` (
  `rateKey` varchar(64) NOT NULL COMMENT 'レート制限キー（sha256）',
  `windowStart` int(11) NOT NULL COMMENT '窓の開始unixtime',
  `count` int(11) NOT NULL DEFAULT 0 COMMENT '窓の中の回数'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='レート制限用カウンタ';

-- --------------------------------------------------------

--
-- ビュー用の代替構造 `USER_TOKEN_VIEW`
-- (実際のビューを参照するには下にあります)
--
CREATE TABLE `USER_TOKEN_VIEW` (
`secretId` varchar(64)
,`userId` varchar(64)
,`userCreatedAt` int(11)
,`status` text
,`token` text
,`tokenCreatedAt` int(11)
);

-- --------------------------------------------------------

--
-- ビュー用の構造 `USER_MAIL_VIEW`
--
DROP TABLE IF EXISTS `USER_MAIL_VIEW`;

CREATE VIEW `USER_MAIL_VIEW`  AS SELECT `user_list`.`secretId` AS `secretId`, `user_list`.`userId` AS `userId`, `user_list`.`createdAt` AS `createdAt`, `user_list`.`status` AS `status`, `user_mail_list`.`mailAddress` AS `mailAddress`, `user_mail_list`.`status` AS `mailStatus`, `user_mail_list`.`token` AS `mailToken` FROM (`user_mail_list` join `user_list`) WHERE (`user_mail_list`.`secretId` = `user_list`.`secretId`) ;

-- --------------------------------------------------------

--
-- ビュー用の構造 `USER_PROFILE_VIEW`
--
DROP TABLE IF EXISTS `USER_PROFILE_VIEW`;

CREATE VIEW `USER_PROFILE_VIEW`  AS SELECT `user_list`.`secretId` AS `secretId`, `user_list`.`userId` AS `userId`, `user_list`.`createdAt` AS `createdAt`, `user_list`.`status` AS `status`, `user_profile_list`.`icon` AS `icon`, `user_profile_list`.`coverImg` AS `coverImg`, `user_profile_list`.`name` AS `name`, `user_profile_list`.`message` AS `message` FROM (`user_list` join `user_profile_list`) WHERE (`user_list`.`secretId` = `user_profile_list`.`secretId`) ;

-- --------------------------------------------------------

--
-- ビュー用の構造 `USER_TOKEN_VIEW`
--
DROP TABLE IF EXISTS `USER_TOKEN_VIEW`;

CREATE VIEW `USER_TOKEN_VIEW`  AS SELECT `user_list`.`secretId` AS `secretId`, `user_list`.`userId` AS `userId`, `user_list`.`createdAt` AS `userCreatedAt`, `user_list`.`status` AS `status`, `user_accesstoken_list`.`token` AS `token`, `user_accesstoken_list`.`createdAt` AS `tokenCreatedAt` FROM (`user_list` join `user_accesstoken_list`) WHERE (`user_list`.`secretId` = `user_accesstoken_list`.`secretId`) ;

--
-- ダンプしたテーブルのインデックス
--

--
-- テーブルのインデックス `api_list`
--
ALTER TABLE `api_list`
  ADD PRIMARY KEY (`secretId`),
  ADD KEY `apiId` (`apiId`);

--
-- テーブルのインデックス `api_listForView`
--
ALTER TABLE `api_listForView`
  ADD PRIMARY KEY (`secretId`);

--
-- テーブルのインデックス `follow_list`
--
ALTER TABLE `follow_list`
  ADD PRIMARY KEY (`followId`),
  ADD UNIQUE KEY `followPair` (`fromUserId`, `toUserId`),
  ADD KEY `toUserId` (`toUserId`);

--
-- テーブルのインデックス `location_list`
--
ALTER TABLE `location_list`
  ADD PRIMARY KEY (`secretId`);

--
-- テーブルのインデックス `mail_list`
--
ALTER TABLE `mail_list`
  ADD PRIMARY KEY (`secretId`);

--
-- テーブルのインデックス `push_token_list`
--
ALTER TABLE `push_token_list`
  ADD PRIMARY KEY (`pushId`),
  ADD KEY `secretId` (`secretId`);

--
-- テーブルのインデックス `user_accesstoken_list`
--
ALTER TABLE `user_accesstoken_list`
  ADD PRIMARY KEY (`tokenId`),
  ADD KEY `secretId` (`secretId`);

--
-- テーブルのインデックス `user_list`
--
ALTER TABLE `user_list`
  ADD PRIMARY KEY (`secretId`),
  ADD UNIQUE KEY `userId` (`userId`);

--
-- テーブルのインデックス `user_mail_list`
--
ALTER TABLE `user_mail_list`
  ADD PRIMARY KEY (`secretId`),
  ADD KEY `mailAddress` (`mailAddress`);

--
-- テーブルのインデックス `user_profile_list`
--
ALTER TABLE `user_profile_list`
  ADD PRIMARY KEY (`secretId`);

--
-- テーブルのインデックス `user_secret_list`
--
ALTER TABLE `user_secret_list`
  ADD PRIMARY KEY (`secretId`);

--
-- テーブルのインデックス `rate_limit_list`
--
ALTER TABLE `rate_limit_list`
  ADD PRIMARY KEY (`rateKey`);
COMMIT;

/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;

