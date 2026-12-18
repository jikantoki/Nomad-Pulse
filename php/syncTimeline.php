<?php
require_once '../env.php'; //環境変数読み込み
require_once './settings.php'; //ルートディレクトリ読み込み
require_once DIR_ROOT . '/php/myAutoLoad.php'; //自動読み込み
require_once DIR_ROOT . '/php/functions/authAPIforUse.php'; //APIが有効かどうか自動判定
require_once DIR_ROOT . '/php/functions/authAccountforUse.php'; //ログイン状態が有効かどうか判定

/**
 * タイムライン同期と移動距離コイン付与
 *
 * - DB（timeline_entry_list）が正で、端末の timeline.json はキャッシュ。
 *   初回同期では端末の既存分がそのままアップロードされ、そのまま移行になる。
 * - コインは「タイムラインに記録された移動距離」に対して 1km = 1コイン。
 *   距離はクライアント申告を信用せず、経路（path）からサーバーで再計算する。
 *   異常速度（250km/h超、または時刻が進んでいないのに距離がある）の区間は数えない。
 * - coin_credit_list にエントリーごとの「数えた距離の最大値」を残すので、
 *   タイムライン削除後の再アップロードや、同じエントリーの再送で二重に増えない。
 *   削除しても獲得済みコインは減らない。端数（1km未満）は累計距離に繰り越す。
 * - 複数端末ログイン時は「一日単位で移動距離の多い方の端末」を採用する。
 *   日付はエントリー開始時刻の Asia/Tokyo 日付（深夜跨ぎの移動は開始日に寄せる）。
 *   表示（応答 entries）とコインは採用端末の分だけが対象。非採用端末の記録も
 *   DBに残り、その日の距離で逆転したら採用が切り替わる。
 *   採用判定の距離は coin_credit_list の creditedMeters（=有効距離の最大値）合計で、
 *   エントリー削除後も判定がぶれない。移動が無い日は記録時間の長い端末を採用する。
 * - 走行距離ボーナス: 累計マイルストーン・日次・週間・連続記録ストリーク
 *   （php/functions/coinBonus.php、付与記録テーブルで二重防止。
 *   付与があった分は応答 bonuses に入り、進捗は bonusProgress に入る）。
 * - 招待特典: 自分の累計移動距離が10kmに到達したら、招待してくれた側へ
 *   2,000コイン付与する（php/functions/invite.php、rewardedAt で二重防止）。
 * - ログインボーナス: 日本時間の日付で1日1回、その日最初の同期で500コイン付与する
 *   （ログイン状態を保持したまま日付が変わっても、その日最初にアプリを開けば貰える。
 *   coin_login_bonus_list の主キーで二重付与を防ぐ）
 *
 * リクエスト: POST JSON {deviceId, deviceName, entries:[...], deletedIds:[...],
 *                        sinceUpdatedAt:number, knownAdopted:{'YYYY-MM-DD':deviceShort}}
 * 応答: {status:'ok', serverTime, entries:[採用端末の差分＋採用が変わった日の全件],
 *        adoptedDeviceByDay:{'YYYY-MM-DD':deviceShort}, adoptedChangedDays:[...],
 *        deviceNames:{deviceShort:名前}, myDeviceShort, adoptedDays, notAdoptedDays,
 *        loginBonus:{granted, coins, date},
 *        coin:{balance, earnedCoins, totalDistanceM, remainderM}}
 */

// $id / $secretId は authAccountforUse.php で認証済み
enforceRateLimit('syncTimeline:' . $secretId, 120, 60);

$rawBody = file_get_contents('php://input');
$body = json_decode($rawBody === false ? '' : $rawBody, true);
if (!is_array($body)) {
  http_response_code(400);
  echo json_encode(['status' => 'invalid', 'reason' => 'invalid json body', 'errCode' => 4001]);
  exit;
}
$deviceId = $body['deviceId'] ?? null;
if (!is_string($deviceId) || !preg_match('/^[A-Za-z0-9-]{8,64}$/', $deviceId)) {
  http_response_code(400);
  echo json_encode(['status' => 'invalid', 'reason' => 'invalid deviceId', 'errCode' => 4003]);
  exit;
}
// エントリーIDの接頭辞になる端末ID短縮（クライアントの getDeviceShort と同じ作り方）
$deviceShort = substr(strtolower(preg_replace('/[^A-Za-z0-9]/', '', $deviceId)), 0, 8);
$deviceName = isset($body['deviceName']) && is_string($body['deviceName'])
  ? mb_substr($body['deviceName'], 0, 100)
  : null;
$entries = $body['entries'] ?? [];
$deletedIds = $body['deletedIds'] ?? [];
$sinceUpdatedAt = isset($body['sinceUpdatedAt']) && is_numeric($body['sinceUpdatedAt'])
  ? max(0, (int) $body['sinceUpdatedAt'])
  : 0;
$knownAdopted = [];
if (isset($body['knownAdopted']) && is_array($body['knownAdopted'])) {
  foreach ($body['knownAdopted'] as $day => $short) {
    if (is_string($day) && preg_match('/^[0-9]{4}-[0-9]{2}-[0-9]{2}$/', $day)
      && is_string($short) && preg_match('/^[a-z0-9]{4,16}$/', $short)) {
      $knownAdopted[$day] = $short;
    }
  }
}
if (!is_array($entries) || !is_array($deletedIds) || count($entries) > 500 || count($deletedIds) > 500) {
  http_response_code(400);
  echo json_encode(['status' => 'invalid', 'reason' => 'too many entries', 'errCode' => 4002]);
  exit;
}

$nowSec = time();
$nowMs = $nowSec * 1000;
// 端末の時計ずれを少しだけ許容する（未来の記録でコインを先取りさせない）
$maxFutureMs = $nowMs + 5 * 60 * 1000;

/** 開始時刻（ms）の Asia/Tokyo 日付キー。深夜跨ぎの移動は開始日に寄せる */
function timelineDayKey($startMs)
{
  return gmdate('Y-m-d', intdiv((int) $startMs, 1000) + 9 * 3600);
}

/** 端末ID（UUID）から短縮形を作る */
function timelineDeviceShort($deviceId)
{
  return substr(strtolower(preg_replace('/[^A-Za-z0-9]/', '', (string) $deviceId)), 0, 8);
}

/** 2点間の距離（メートル、Haversine）。クライアントの distanceM と同じ式 */
function timelineDistanceM($lat1, $lng1, $lat2, $lng2)
{
  $r = 6371000.0;
  $toRad = M_PI / 180.0;
  $dLat = ($lat2 - $lat1) * $toRad;
  $dLng = ($lng2 - $lng1) * $toRad;
  $a = sin($dLat / 2) ** 2
    + cos($lat1 * $toRad) * cos($lat2 * $toRad) * sin($dLng / 2) ** 2;
  return 2 * $r * atan2(sqrt($a), sqrt(max(0.0, 1.0 - $a)));
}

/**
 * 経路から有効移動距離（メートル、整数）を再計算する
 * - 時刻が進んでいない（dt<=0）のに距離がある区間はGPS飛びとして数えない
 * - 250km/hを超える区間は数えない（飛行機・GPS飛び・偽造対策）
 * - 1区間50km超も数えない（時刻が大きく空いた区間の直線距離を稼がせない）
 */
function timelineValidDistanceM($path)
{
  $maxSpeedMps = 250000 / 3600; // 250km/h
  $total = 0.0;
  for ($i = 1; $i < count($path); $i++) {
    [$lat1, $lng1, $t1] = $path[$i - 1];
    [$lat2, $lng2, $t2] = $path[$i];
    $dtSec = ($t2 - $t1) / 1000.0;
    $d = timelineDistanceM($lat1, $lng1, $lat2, $lng2);
    if ($d <= 0) {
      continue;
    }
    if ($dtSec <= 0 || $d > 50000 || $d / $dtSec > $maxSpeedMps) {
      continue;
    }
    $total += $d;
  }
  return (int) floor($total);
}

function timelineIsLatLng($lat, $lng)
{
  return is_numeric($lat) && is_numeric($lng)
    && (float) $lat >= -90 && (float) $lat <= 90
    && (float) $lng >= -180 && (float) $lng <= 180;
}

// ---- 入力検証（不正なエントリーは黙って飛ばし、全体は失敗させない） ----
$validEntries = [];
foreach ($entries as $entry) {
  if (!is_array($entry)) {
    continue;
  }
  $type = $entry['type'] ?? null;
  $start = $entry['start'] ?? null;
  $end = $entry['end'] ?? null;
  if (($type !== 'stay' && $type !== 'move') || !is_numeric($start) || !is_numeric($end)) {
    continue;
  }
  $start = (int) $start;
  $end = (int) $end;
  // entryId は「自端末短縮＋種別＋開始時刻」の決定的IDだけ受け付ける
  // （同じ経路を別IDで量産する手口と、他端末の記録の上書きを塞ぐ）
  $entryId = $deviceShort . '-' . $type . '-' . $start;
  if (($entry['id'] ?? $entryId) !== $entryId) {
    continue;
  }
  if ($start <= 0 || $end < $start || $start > $maxFutureMs || $end > $maxFutureMs) {
    continue;
  }
  if (!timelineIsLatLng($entry['lat'] ?? null, $entry['lng'] ?? null)) {
    continue;
  }
  $lat = (float) $entry['lat'];
  $lng = (float) $entry['lng'];
  $samples = isset($entry['samples']) && is_numeric($entry['samples'])
    ? max(1, min(1000000, (int) $entry['samples']))
    : 1;
  $address = null;
  $path = null;
  $distanceM = 0;
  if ($type === 'stay') {
    if (isset($entry['address']) && is_string($entry['address']) && $entry['address'] !== '') {
      $address = mb_substr($entry['address'], 0, 500);
    }
  } else {
    $rawPath = $entry['path'] ?? null;
    if (!is_array($rawPath) || count($rawPath) === 0 || count($rawPath) > 5000) {
      continue;
    }
    $path = [];
    $pathOk = true;
    foreach ($rawPath as $point) {
      if (!is_array($point) || count($point) < 3
        || !timelineIsLatLng($point[0] ?? null, $point[1] ?? null)
        || !is_numeric($point[2] ?? null)) {
        $pathOk = false;
        break;
      }
      $t = (int) $point[2];
      if ($t <= 0 || $t > $maxFutureMs) {
        $pathOk = false;
        break;
      }
      $path[] = [(float) $point[0], (float) $point[1], $t];
    }
    if (!$pathOk) {
      continue;
    }
    $samples = count($path);
    $distanceM = timelineValidDistanceM($path);
  }
  $validEntries[] = [
    'entryId' => $entryId,
    'type' => $type,
    'lat' => $lat,
    'lng' => $lng,
    'startAt' => $start,
    'endAt' => $end,
    'samples' => $samples,
    'address' => $address,
    'path' => $path === null ? null : json_encode($path),
    'distanceM' => $distanceM,
  ];
}

$validDeletedIds = [];
foreach ($deletedIds as $deletedId) {
  // 自端末のエントリーだけ消せる
  if (is_string($deletedId)
    && preg_match('/^' . preg_quote($deviceShort, '/') . '-(stay|move)-[0-9]{1,16}$/', $deletedId)) {
    $validDeletedIds[] = $deletedId;
  }
}

// ---- 保存・採用判定・コイン計算（トランザクション） ----
$pdo = SQLConnect();
$pdo->beginTransaction();
try {
  $upsert = $pdo->prepare(
    'insert into timeline_entry_list
       (secretId, entryId, deviceId, deviceName, type, lat, lng, startAt, endAt, samples, address, path, distanceM, updatedAt)
     values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
     on duplicate key update
       deviceId = values(deviceId), deviceName = values(deviceName),
       type = values(type), lat = values(lat), lng = values(lng),
       startAt = values(startAt), endAt = values(endAt), samples = values(samples),
       address = values(address), path = values(path),
       distanceM = values(distanceM), updatedAt = values(updatedAt)'
  );
  // 数えた距離は最大値だけを残す（短くなった再送・削除後の再送で減らさない）
  $creditUpsert = $pdo->prepare(
    'insert into coin_credit_list (secretId, entryId, deviceId, startAt, creditedMeters)
     values (?, ?, ?, ?, ?)
     on duplicate key update creditedMeters = greatest(creditedMeters, values(creditedMeters))'
  );
  foreach ($validEntries as $entry) {
    $upsert->execute([
      $secretId, $entry['entryId'], $deviceId, $deviceName, $entry['type'],
      $entry['lat'], $entry['lng'], $entry['startAt'], $entry['endAt'],
      $entry['samples'], $entry['address'], $entry['path'], $entry['distanceM'], $nowSec,
    ]);
    if ($entry['type'] === 'move' && $entry['distanceM'] > 0) {
      $creditUpsert->execute([$secretId, $entry['entryId'], $deviceId, $entry['startAt'], $entry['distanceM']]);
    }
  }

  // 削除はタイムライン本体だけ。coin_credit_list と coin_wallet は残す
  // （獲得済みコインは消えず、同じ移動を戻しても二重に増えない）
  if (count($validDeletedIds) > 0) {
    $placeholders = implode(',', array_fill(0, count($validDeletedIds), '?'));
    $delete = $pdo->prepare(
      'delete from timeline_entry_list where secretId = ? and entryId in (' . $placeholders . ')'
    );
    $delete->execute(array_merge([$secretId], $validDeletedIds));
  }

  // ---- 日単位の採用端末判定 ----
  // スコアは端末別・日別の creditedMeters 合計。移動が無い日は記録時間で決める。
  // 同点は端末ID短縮の辞書順で決定的に選ぶ（端末ごとに結果がぶれないため）
  $scores = [];    // [day][deviceShort] => 有効距離合計m
  $durations = []; // [day][deviceShort] => 記録時間合計ms
  $deviceNames = []; // [deviceShort] => 端末名
  $creditStmt = $pdo->prepare(
    'select deviceId, startAt, creditedMeters from coin_credit_list where secretId = ?'
  );
  $creditStmt->execute([$secretId]);
  foreach ($creditStmt->fetchAll() as $row) {
    $day = timelineDayKey($row['startAt']);
    $short = timelineDeviceShort($row['deviceId']);
    $scores[$day][$short] = ($scores[$day][$short] ?? 0) + (int) $row['creditedMeters'];
  }
  $lightStmt = $pdo->prepare(
    'select deviceId, deviceName, startAt, endAt from timeline_entry_list where secretId = ?'
  );
  $lightStmt->execute([$secretId]);
  foreach ($lightStmt->fetchAll() as $row) {
    $day = timelineDayKey($row['startAt']);
    $short = timelineDeviceShort($row['deviceId']);
    $durations[$day][$short] = ($durations[$day][$short] ?? 0)
      + max(0, (int) $row['endAt'] - (int) $row['startAt']);
    if (!empty($row['deviceName'])) {
      $deviceNames[$short] = $row['deviceName'];
    }
    // 移動が無い日も採用判定の対象にする
    if (!isset($scores[$day][$short])) {
      $scores[$day][$short] = $scores[$day][$short] ?? 0;
    }
  }
  $adoptedByDay = [];
  $adoptedDistanceByDay = []; // 日付 => 採用端末のその日の有効距離m（ボーナス判定用）
  $recordedDays = []; // 採用エントリーのある日（ストリーク判定用）
  $totalDistanceM = 0;
  foreach ($scores as $day => $byDevice) {
    $best = null;
    foreach ($byDevice as $short => $score) {
      if ($best === null
        || $score > $byDevice[$best]
        || ($score === $byDevice[$best]
          && ($durations[$day][$short] ?? 0) > ($durations[$day][$best] ?? 0))
        || ($score === $byDevice[$best]
          && ($durations[$day][$short] ?? 0) === ($durations[$day][$best] ?? 0)
          && strcmp($short, $best) < 0)) {
        $best = $short;
      }
    }
    $adoptedByDay[$day] = $best;
    $adoptedDistanceByDay[$day] = $byDevice[$best];
    if (isset($durations[$day][$best])) {
      $recordedDays[$day] = true;
    }
    // コイン対象は日ごとに採用端末の分だけ。日ごとの最大値の総和なので、
    // 採用端末が入れ替わっても累計は減らない
    $totalDistanceM += $byDevice[$best];
  }
  ksort($adoptedByDay);

  // クライアントが知っている採用と違う日（逆転・新規・消滅）は、その日の採用分を全件返す
  $adoptedChangedDays = [];
  foreach ($adoptedByDay as $day => $short) {
    if (($knownAdopted[$day] ?? null) !== $short) {
      $adoptedChangedDays[] = $day;
    }
  }
  foreach ($knownAdopted as $day => $short) {
    if (!isset($adoptedByDay[$day])) {
      $adoptedChangedDays[] = $day;
    }
  }

  // 自端末の採用状況（記録がある日だけ数える）
  $adoptedDays = 0;
  $notAdoptedDays = 0;
  foreach ($durations as $day => $byDevice) {
    if (isset($byDevice[$deviceShort])) {
      if (($adoptedByDay[$day] ?? null) === $deviceShort) {
        $adoptedDays++;
      } else {
        $notAdoptedDays++;
      }
    }
  }

  // ---- 財布（earnedCoins の増加分だけ balance に加算） ----
  $pdo->prepare(
    'insert ignore into coin_wallet (secretId, balance, earnedCoins, totalDistanceM, updatedAt)
     values (?, 0, 0, 0, ?)'
  )->execute([$secretId, $nowSec]);
  $walletStmt = $pdo->prepare('select * from coin_wallet where secretId = ? for update');
  $walletStmt->execute([$secretId]);
  $wallet = $walletStmt->fetch();

  // ログインボーナス（日本時間の日付で1日1回500コイン）。
  // 財布の行ロックの中で付与記録を入れるので、同時同期でも二重に付かない
  $bonusDate = gmdate('Y-m-d', $nowSec + 9 * 3600);
  $bonusStmt = $pdo->prepare(
    'insert ignore into coin_login_bonus_list (secretId, bonusDate, coins, createdAt)
     values (?, ?, 500, ?)'
  );
  $bonusStmt->execute([$secretId, $bonusDate, $nowSec]);
  $loginBonusGranted = $bonusStmt->rowCount() > 0;

  // 1km = 1コイン。端数は totalDistanceM に残って次回に繰り越される
  $earnedCoins = intdiv($totalDistanceM, 1000);
  $oldEarned = (int) $wallet['earnedCoins'];
  $delta = max(0, $earnedCoins - $oldEarned);
  $balance = (int) $wallet['balance'] + $delta + ($loginBonusGranted ? 500 : 0);
  $earnedCoins = max($oldEarned, $earnedCoins);
  $totalDistanceM = max((int) $wallet['totalDistanceM'], $totalDistanceM);
  $pdo->prepare(
    'update coin_wallet set balance = ?, earnedCoins = ?, totalDistanceM = ?, updatedAt = ?
     where secretId = ?'
  )->execute([$balance, $earnedCoins, $totalDistanceM, $nowSec, $secretId]);

  // 招待特典: 自分の採用済み累計移動距離が INVITE_REWARD_DISTANCE_M に
  // 到達していたら、招待してくれた側へ INVITE_BONUS_INVITER コイン付与する
  // （rewardedAt 更新で二重付与防止。再同期しても増えない）
  grantInviteRewardIfReached($pdo, $secretId, $totalDistanceM);

  // 走行距離ボーナスとマイルストーン（日次・週間・ストリーク・累計）。
  // 付与記録テーブルで二重防止し、付与分は balance に加算される
  $bonusResult = grantCoinBonuses(
    $pdo, $secretId, $totalDistanceM, $adoptedDistanceByDay, $recordedDays
  );
  $balance += $bonusResult['grantedCoins'];

  // ---- 応答エントリー：採用端末の差分＋採用が変わった日の全件 ----
  $changedDayNumbers = [];
  foreach ($adoptedChangedDays as $day) {
    // Asia/Tokyo の日付を「1970-01-01からの日数」に直す（SQL側の式と合わせる）
    $changedDayNumbers[] = intdiv(strtotime($day . ' UTC'), 86400);
  }
  $sql = 'select entryId, deviceId, type, lat, lng, startAt, endAt, samples, address, path
          from timeline_entry_list
          where secretId = ? and (updatedAt >= ?';
  $params = [$secretId, $sinceUpdatedAt];
  if (count($changedDayNumbers) > 0) {
    $placeholders = implode(',', array_fill(0, count($changedDayNumbers), '?'));
    $sql .= ' or floor((startAt + 32400000) / 86400000) in (' . $placeholders . ')';
    $params = array_merge($params, $changedDayNumbers);
  }
  $sql .= ') order by startAt asc limit 10000';
  $select = $pdo->prepare($sql);
  $select->execute($params);
  $rows = $select->fetchAll();

  $pdo->commit();
} catch (Throwable $e) {
  $pdo->rollBack();
  throw $e;
}

$outEntries = [];
foreach ($rows as $row) {
  // 非採用端末の分は返さない（DBには残る）
  $day = timelineDayKey($row['startAt']);
  if (($adoptedByDay[$day] ?? null) !== timelineDeviceShort($row['deviceId'])) {
    continue;
  }
  $out = [
    'id' => $row['entryId'],
    'type' => $row['type'],
    'lat' => (float) $row['lat'],
    'lng' => (float) $row['lng'],
    'start' => (int) $row['startAt'],
    'end' => (int) $row['endAt'],
  ];
  if ($row['type'] === 'stay') {
    $out['samples'] = (int) $row['samples'];
    $out['address'] = $row['address'];
  } else {
    $decoded = json_decode($row['path'] ?? '[]', true);
    $out['path'] = is_array($decoded) ? $decoded : [];
  }
  $outEntries[] = $out;
}

echo json_encode([
  'status' => 'ok',
  'serverTime' => $nowSec,
  'entries' => $outEntries,
  'adoptedDeviceByDay' => $adoptedByDay,
  'adoptedChangedDays' => $adoptedChangedDays,
  'deviceNames' => $deviceNames,
  'myDeviceShort' => $deviceShort,
  'adoptedDays' => $adoptedDays,
  'notAdoptedDays' => $notAdoptedDays,
  'loginBonus' => [
    'granted' => $loginBonusGranted,
    'coins' => 500,
    'date' => $bonusDate,
  ],
  'bonuses' => $bonusResult['granted'],
  'bonusProgress' => $bonusResult['progress'],
  'coin' => [
    'balance' => $balance,
    'earnedCoins' => $earnedCoins,
    'totalDistanceM' => $totalDistanceM,
    'remainderM' => $totalDistanceM % 1000,
  ],
]);
