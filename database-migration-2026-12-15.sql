-- Nomad Pulse 2026-12-15 セキュリティ・省電力対応のマイグレーション
-- 新しいPHPをデプロイする前に、必ずこのSQLを先に実行してください。
-- （OTP期限列とレート制限テーブルがないとログイン・登録が失敗します）

-- 1. OTPの期限・試行回数・リセット用トークンの分離
ALTER TABLE `user_secret_list`
  ADD COLUMN `otpExpiresAt` int(11) DEFAULT NULL COMMENT 'ログインOTPの有効期限unixtime',
  ADD COLUMN `otpRetryCount` int(11) NOT NULL DEFAULT 0 COMMENT 'ログインOTPの試行回数',
  ADD COLUMN `resetOtp` text COMMENT 'パスワードリセット用トークン（ハッシュ）',
  ADD COLUMN `resetOtpExpiresAt` int(11) DEFAULT NULL COMMENT 'リセット用トークンの有効期限unixtime',
  ADD COLUMN `resetOtpRetryCount` int(11) NOT NULL DEFAULT 0 COMMENT 'リセット用トークンの試行回数';

-- 発行済みの旧OTPは期限なしで残っているので、すべて無効化する（再発行で使える）
UPDATE `user_secret_list` SET `otp` = NULL;

-- 2. レート制限用テーブル
CREATE TABLE IF NOT EXISTS `rate_limit_list` (
  `rateKey` varchar(64) NOT NULL COMMENT 'レート制限キー（sha256）',
  `windowStart` int(11) NOT NULL COMMENT '窓の開始unixtime',
  `count` int(11) NOT NULL DEFAULT 0 COMMENT '窓の中の回数',
  PRIMARY KEY (`rateKey`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='レート制限用カウンタ';

-- 3. 検索用インデックス
ALTER TABLE `api_list` MODIFY `apiId` varchar(255) NOT NULL, ADD KEY `apiId` (`apiId`);
ALTER TABLE `user_mail_list` MODIFY `mailAddress` varchar(255) NOT NULL, ADD KEY `mailAddress` (`mailAddress`);
ALTER TABLE `user_accesstoken_list` ADD KEY `secretId` (`secretId`);
ALTER TABLE `push_token_list` ADD KEY `secretId` (`secretId`);
ALTER TABLE `follow_list` ADD KEY `toUserId` (`toUserId`);

-- 4. 友達関係の重複を掃除してから一意制約を付ける（古い行を残す）
DELETE f1 FROM `follow_list` f1
  JOIN `follow_list` f2
    ON f1.fromUserId = f2.fromUserId
   AND f1.toUserId = f2.toUserId
   AND f1.unixtime > f2.unixtime;
ALTER TABLE `follow_list` ADD UNIQUE KEY `followPair` (`fromUserId`, `toUserId`);

-- 5. タイムラインDB化と移動距離コイン（1km=1コイン）
-- CREATE TABLE IF NOT EXISTS なので、再実行しても既存データは消えません。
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
