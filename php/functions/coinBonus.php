<?php

/**
 * 走行距離ボーナスとマイルストーン
 *
 * 判定はすべて syncTimeline.php のコイン再計算時（トランザクション内）に行い、
 * 付与記録テーブルで二重付与を防ぐ。コインは coin_wallet.balance への加算で、
 * 移動距離分の earnedCoins とは混ぜない。日付はすべて Asia/Tokyo。
 *
 * - 累計距離マイルストーン: 採用済み累計移動距離（totalDistanceM）で判定、各1回だけ。
 *   既存ユーザーの初回同期では過去分が一括付与される（仕様）。
 * - 日次ボーナス: その日の採用距離 10km以上で+50、50km以上で+200（大きい方のみ。
 *   10km達成後に同日50kmへ伸びたら差額+150を追加付与）。判定範囲は直近
 *   COIN_BONUS_LOOKBACK_DAYS 日まで（それより古い日の分は付与しない）。
 * - 週間ボーナス: 月曜開始の週で採用距離合計100km以上なら+500/週。
 *   週の途中で達成したらその時点で付与。判定範囲は日次と同じ直近分まで。
 * - 連続記録ストリーク: 採用エントリーのある日が7日連続で+500、30日連続で+3,000。
 *   ストリーク開始日をキーにするので、途切れて再達成すれば再付与される。
 *   判定は直近の連続分のみ（過去のストリークを遡っては付与しない）。
 * - 称号: 累計100km「ウォーカー」/ 1,000km「ノマド」/ 10,000km「レジェンド」。
 *   称号自体にコイン付与はなし（マイルストーンと重なるため）。
 */

/** 累計距離マイルストーン（km => コイン）。10,000km以降は10,000kmごとに下の額 */
define('COIN_MILESTONES', [
  10 => 100,
  50 => 300,
  100 => 500,
  500 => 2000,
  1000 => 5000,
  5000 => 20000,
  10000 => 50000,
]);
/** 10,000km以降のマイルストーン間隔（km）と付与コイン */
define('COIN_MILESTONE_REPEAT_KM', 10000);
define('COIN_MILESTONE_REPEAT_COINS', 50000);
/** 日次ボーナス（ティア => [必要距離m, コイン]）。大きい方のみ、差額追加付与 */
define('COIN_DAILY_BONUS_TIERS', [
  1 => [10000, 50],
  2 => [50000, 200],
]);
/** 週間ボーナス（月曜開始の週でこの距離以上なら付与） */
define('COIN_WEEKLY_BONUS_DISTANCE_M', 100000);
define('COIN_WEEKLY_BONUS_COINS', 500);
/** 連続記録ストリークボーナス（連続日数 => コイン） */
define('COIN_STREAK_BONUSES', [
  7 => 500,
  30 => 3000,
]);
/** 日次・週間ボーナスの判定範囲（直近何日まで遡るか） */
define('COIN_BONUS_LOOKBACK_DAYS', 31);
/** 称号（累計km => 称号） */
define('COIN_TITLES', [
  100 => 'ウォーカー',
  1000 => 'ノマド',
  10000 => 'レジェンド',
]);

/** 今日（Asia/Tokyo）の日付キー */
function coinBonusToday()
{
  return gmdate('Y-m-d', time() + 9 * 3600);
}

/** 日付キーに日数を足す */
function coinBonusAddDays($day, $days)
{
  return gmdate('Y-m-d', strtotime($day . ' UTC') + $days * 86400);
}

/** その日が属する週の開始日（月曜） */
function coinBonusWeekStart($day)
{
  $dow = (int) gmdate('N', strtotime($day . ' UTC')); // 1=月曜 ... 7=日曜
  return coinBonusAddDays($day, -($dow - 1));
}

/**
 * 累計距離に対するマイルストーン一覧（達成済み分＋次の1件）。
 * @return array<int, array{km:int, coins:int, achieved:bool}>
 */
function coinMilestoneList($totalDistanceM)
{
  $totalKm = intdiv((int) $totalDistanceM, 1000);
  $list = [];
  foreach (COIN_MILESTONES as $km => $coins) {
    $list[] = ['km' => $km, 'coins' => $coins, 'achieved' => $totalKm >= $km];
  }
  // 10,000km以降は10,000kmごと（達成済み分＋次の1件まで出す）
  for ($km = COIN_MILESTONE_REPEAT_KM * 2; ; $km += COIN_MILESTONE_REPEAT_KM) {
    $achieved = $totalKm >= $km;
    $list[] = ['km' => $km, 'coins' => COIN_MILESTONE_REPEAT_COINS, 'achieved' => $achieved];
    if (!$achieved) {
      break;
    }
  }
  return $list;
}

/** 現在の称号と次の称号（無ければ null） */
function coinTitleInfo($totalDistanceM)
{
  $totalKm = intdiv((int) $totalDistanceM, 1000);
  $current = null;
  $next = null;
  foreach (COIN_TITLES as $km => $title) {
    if ($totalKm >= $km) {
      $current = ['km' => $km, 'title' => $title];
    } elseif ($next === null) {
      $next = ['km' => $km, 'title' => $title];
    }
  }
  return ['current' => $current, 'next' => $next];
}

/**
 * ボーナス判定と付与。syncTimeline.php のトランザクション内で呼ぶ。
 *
 * @param array $adoptedDistanceByDay 日付キー => その日の採用距離m
 * @param array $recordedDays 採用エントリーのある日付キーの集合（day => true）
 * @return array{granted: array, grantedCoins: int, progress: array}
 */
function grantCoinBonuses($pdo, $secretId, $totalDistanceM, $adoptedDistanceByDay, $recordedDays)
{
  $today = coinBonusToday();
  $lookbackStart = coinBonusAddDays($today, -(COIN_BONUS_LOOKBACK_DAYS - 1));
  $granted = [];
  $grantedCoins = 0;
  $now = time();

  // ---- 累計距離マイルストーン（各1回だけ。初回同期で過去分も一括付与） ----
  $milestones = coinMilestoneList($totalDistanceM);
  $milestoneInsert = $pdo->prepare(
    'insert ignore into coin_milestone_list (secretId, milestoneKm, coins, createdAt)
     values (?, ?, ?, ?)'
  );
  foreach ($milestones as $milestone) {
    if (!$milestone['achieved']) {
      continue;
    }
    $milestoneInsert->execute([$secretId, $milestone['km'], $milestone['coins'], $now]);
    if ($milestoneInsert->rowCount() > 0) {
      $granted[] = [
        'type' => 'milestone',
        'label' => '累計' . number_format($milestone['km']) . 'km達成',
        'coins' => $milestone['coins'],
      ];
      $grantedCoins += $milestone['coins'];
    }
  }

  // ---- 日次ボーナス（直近分のみ。ティアが上がったら差額を追加付与） ----
  $dailySelect = $pdo->prepare(
    'select tier, coins from coin_daily_bonus_list where secretId = ? and bonusDate = ?'
  );
  $dailyUpsert = $pdo->prepare(
    'insert into coin_daily_bonus_list (secretId, bonusDate, tier, coins, createdAt, updatedAt)
     values (?, ?, ?, ?, ?, ?)
     on duplicate key update tier = values(tier), coins = values(coins), updatedAt = values(updatedAt)'
  );
  foreach ($adoptedDistanceByDay as $day => $distanceM) {
    if ($day < $lookbackStart || $day > $today) {
      continue;
    }
    $tier = 0;
    $tierCoins = 0;
    foreach (COIN_DAILY_BONUS_TIERS as $t => [$needM, $coins]) {
      if ($distanceM >= $needM && $t > $tier) {
        $tier = $t;
        $tierCoins = $coins;
      }
    }
    if ($tier === 0) {
      continue;
    }
    $dailySelect->execute([$secretId, $day]);
    $row = $dailySelect->fetch();
    $alreadyCoins = $row ? (int) $row['coins'] : 0;
    if ($tierCoins <= $alreadyCoins) {
      continue;
    }
    $dailyUpsert->execute([$secretId, $day, $tier, $tierCoins, $now, $now]);
    $diff = $tierCoins - $alreadyCoins;
    $granted[] = [
      'type' => 'daily',
      'label' => '日次ボーナス（' . $day . '・' . intdiv(COIN_DAILY_BONUS_TIERS[$tier][0], 1000) . 'km達成）',
      'coins' => $diff,
    ];
    $grantedCoins += $diff;
  }

  // ---- 週間ボーナス（月曜開始。直近分のみ、達成した時点で付与） ----
  $weekDistance = []; // weekStart => 合計m
  foreach ($adoptedDistanceByDay as $day => $distanceM) {
    $weekStart = coinBonusWeekStart($day);
    $weekDistance[$weekStart] = ($weekDistance[$weekStart] ?? 0) + $distanceM;
  }
  $weeklyInsert = $pdo->prepare(
    'insert ignore into coin_weekly_bonus_list (secretId, weekStart, coins, createdAt)
     values (?, ?, ?, ?)'
  );
  foreach ($weekDistance as $weekStart => $distanceM) {
    // 週の終わりが判定範囲より前なら対象外（今週・先週など直近分だけ）
    if (coinBonusAddDays($weekStart, 6) < $lookbackStart || $weekStart > $today) {
      continue;
    }
    if ($distanceM < COIN_WEEKLY_BONUS_DISTANCE_M) {
      continue;
    }
    $weeklyInsert->execute([$secretId, $weekStart, COIN_WEEKLY_BONUS_COINS, $now]);
    if ($weeklyInsert->rowCount() > 0) {
      $granted[] = [
        'type' => 'weekly',
        'label' => '週間ボーナス（' . $weekStart . 'の週・100km達成）',
        'coins' => COIN_WEEKLY_BONUS_COINS,
      ];
      $grantedCoins += COIN_WEEKLY_BONUS_COINS;
    }
  }

  // ---- 連続記録ストリーク（直近の連続分のみ判定） ----
  // 今日まだ記録が無くても、昨日まで続いていればストリークは途切れていない扱い
  $streakEnd = isset($recordedDays[$today]) ? $today : coinBonusAddDays($today, -1);
  $streakDays = 0;
  $streakStart = null;
  if (isset($recordedDays[$streakEnd])) {
    $day = $streakEnd;
    while (isset($recordedDays[$day])) {
      $streakStart = $day;
      $streakDays++;
      $day = coinBonusAddDays($day, -1);
    }
  }
  if ($streakStart !== null) {
    $streakInsert = $pdo->prepare(
      'insert ignore into coin_streak_bonus_list (secretId, streakStart, days, coins, createdAt)
       values (?, ?, ?, ?, ?)'
    );
    foreach (COIN_STREAK_BONUSES as $days => $coins) {
      if ($streakDays < $days) {
        continue;
      }
      $streakInsert->execute([$secretId, $streakStart, $days, $coins, $now]);
      if ($streakInsert->rowCount() > 0) {
        $granted[] = [
          'type' => 'streak',
          'label' => $days . '日連続記録',
          'coins' => $coins,
        ];
        $grantedCoins += $coins;
      }
    }
  }

  if ($grantedCoins > 0) {
    creditCoinBalance($pdo, $secretId, $grantedCoins);
  }

  // ---- コインページ表示用の進捗 ----
  $nextMilestone = null;
  foreach ($milestones as $milestone) {
    if (!$milestone['achieved']) {
      $nextMilestone = $milestone;
      break;
    }
  }
  $thisWeekStart = coinBonusWeekStart($today);
  $progress = [
    'todayDistanceM' => (int) ($adoptedDistanceByDay[$today] ?? 0),
    'weekStart' => $thisWeekStart,
    'weekDistanceM' => (int) ($weekDistance[$thisWeekStart] ?? 0),
    'streakDays' => $streakDays,
    'streakStart' => $streakStart,
    'milestones' => $milestones,
    'nextMilestone' => $nextMilestone,
    'title' => coinTitleInfo($totalDistanceM),
  ];

  return ['granted' => $granted, 'grantedCoins' => $grantedCoins, 'progress' => $progress];
}
