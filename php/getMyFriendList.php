<?php
require_once '../env.php'; //環境変数読み込み
require_once './settings.php'; //ルートディレクトリ読み込み
require_once DIR_ROOT . '/php/myAutoLoad.php'; //自動読み込み
require_once DIR_ROOT . '/php/functions/authAPIforUse.php'; //APIが有効かどうか自動判定
require_once DIR_ROOT . '/php/functions/authAccountforUse.php'; //ログイン状態が有効かどうか判定

if (
  !isset($_SERVER['HTTP_ID'])
) {
  echo json_encode([
    'status' => 'invalid',
    'reason' => 'invalid authentication information',
    'errCode' => 10
  ]);
  exit;
}

$id = $_SERVER['HTTP_ID'];
$secretId = idToSecretId($id);

/** 友達に関しては位置情報も送信する */
$withLocation = false;
if (isset($_SERVER['HTTP_WITHLOCATION']) &&
  $_SERVER['HTTP_WITHLOCATION'] == 'true') {
  $withLocation = true;
}

$pdo = SQLConnect();

/**
 * 送受信統合（省電力P5）
 * 自分の位置情報がヘッダーに付いていれば、友達リスト取得と同じリクエストで保存する。
 * 位置が付いていない従来の呼び出しでは何もしない。
 */
$locationUpdated = false;
if ($secretId) {
  $locationUpdated = updateLocationFromHeaders($pdo, $secretId);
}

/**
 * 友達リスト・プロフィール・位置情報を1クエリで取得する
 * （以前は友達1人ごとに3クエリ＋接続を繰り返していた）
 * 位置情報は友達登録が完了している相手の分だけ返す。
 * ipAddress のようなクライアントに不要な列は返さない。
 */
$stmt = $pdo->prepare(
  'select
     f.followId,
     f.fromUserId,
     f.toUserId,
     f.unixtime as followUnixtime,
     f.status,
     u.userId as friendRealId,
     p.icon as profileIcon,
     p.coverImg as profileCoverImg,
     p.name as profileName,
     p.message as profileMessage,
     l.lat as locationLat,
     l.lng as locationLng,
     l.unixtime as locationUnixtime,
     l.batteryLevel as locationBatteryLevel,
     l.batteryCharging as locationBatteryCharging
   from follow_list f
   left join user_list u
     on u.secretId = case when f.fromUserId = ? then f.toUserId else f.fromUserId end
   left join user_profile_list p
     on p.secretId = case when f.fromUserId = ? then f.toUserId else f.fromUserId end
   left join location_list l
     on l.secretId = case when f.fromUserId = ? then f.toUserId else f.fromUserId end
   where f.fromUserId = ? or f.toUserId = ?'
);
$stmt->execute([$secretId, $secretId, $secretId, $secretId, $secretId]);
$rows = $stmt->fetchAll(PDO::FETCH_ASSOC);

$res = [];
foreach ($rows as $row) {
  $friend = [
    'followId' => $row['followId'],
    // 内部ID（secretId）は返さず、申請方向だけを真偽値で伝える
    'isRequestFromMe' => $row['fromUserId'] === $secretId,
    'unixtime' => $row['followUnixtime'],
    'status' => $row['status'],
    'friendProfile' => [
      'icon' => $row['profileIcon'],
      'coverImg' => $row['profileCoverImg'],
      'name' => $row['profileName'],
      'message' => $row['profileMessage'],
    ],
    'friendRealId' => $row['friendRealId'],
  ];
  if ($withLocation && $row['status'] == 'friend') {
    $friend['location'] = $row['locationLat'] === null ? null : [
      'lat' => $row['locationLat'],
      'lng' => $row['locationLng'],
      'unixtime' => $row['locationUnixtime'],
      'batteryLevel' => $row['locationBatteryLevel'],
      'batteryCharging' => $row['locationBatteryCharging'],
    ];
  }
  $res[] = $friend;
}

echo json_encode([
  'status' => 'ok',
  'id' => $id,
  'friendList' => $res,
  'locationUpdated' => $locationUpdated
]);
