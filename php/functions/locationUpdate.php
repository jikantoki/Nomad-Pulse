<?php

/**
 * HTTPヘッダーで送られてきた自分の位置情報を検証して保存する
 * <p>
 * updateGeoLocation.php と、送受信を統合した getMyFriendList.php の両方から使う。
 * 値はすべてプリペアドステートメントで渡し、数値・範囲も検証する。
 * </p>
 *
 * @param PDO $pdo 接続済みのPDO
 * @param string $secretId 内部処理用ユーザーID
 * @return bool 位置情報を保存したら true（ヘッダーが無い／不正な場合は false）
 */
function updateLocationFromHeaders($pdo, $secretId)
{
  if (!isset($_SERVER['HTTP_LAT']) || !isset($_SERVER['HTTP_LNG'])) {
    return false;
  }
  if (!is_numeric($_SERVER['HTTP_LAT']) || !is_numeric($_SERVER['HTTP_LNG'])) {
    return false;
  }
  $lat = (float) $_SERVER['HTTP_LAT'];
  $lng = (float) $_SERVER['HTTP_LNG'];
  if ($lat < -90 || $lat > 90 || $lng < -180 || $lng > 180) {
    return false;
  }

  $batteryLevel = null;
  if (isset($_SERVER['HTTP_BATTERYLEVEL']) && is_numeric($_SERVER['HTTP_BATTERYLEVEL'])) {
    $batteryLevel = (int) round((float) $_SERVER['HTTP_BATTERYLEVEL']);
    if ($batteryLevel < 0 || $batteryLevel > 100) {
      $batteryLevel = null;
    }
  }
  $batteryCharging = null;
  if (isset($_SERVER['HTTP_BATTERYCHARGING'])) {
    $charging = strtolower((string) $_SERVER['HTTP_BATTERYCHARGING']);
    if ($charging === 'true' || $charging === '1') {
      $batteryCharging = 1;
    } elseif ($charging === 'false' || $charging === '0') {
      $batteryCharging = 0;
    }
  }

  $stmt = $pdo->prepare(
    'insert into location_list (secretId, lat, lng, unixtime, ipAddress, batteryLevel, batteryCharging)
     values (?, ?, ?, ?, ?, ?, ?)
     on duplicate key update
       lat = values(lat),
       lng = values(lng),
       unixtime = values(unixtime),
       ipAddress = values(ipAddress),
       batteryLevel = values(batteryLevel),
       batteryCharging = values(batteryCharging)'
  );
  $stmt->execute([
    $secretId,
    $lat,
    $lng,
    time(),
    $_SERVER['REMOTE_ADDR'] ?? '',
    $batteryLevel,
    $batteryCharging,
  ]);
  return true;
}
