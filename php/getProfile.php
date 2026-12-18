<?php
require_once '../env.php'; //環境変数読み込み
require_once './settings.php'; //ルートディレクトリ読み込み
require_once DIR_ROOT . '/php/myAutoLoad.php'; //自動読み込み
require_once DIR_ROOT . '/php/functions/authAPIforUse.php'; //APIが有効かどうか自動判定

if (!isset($_SERVER['HTTP_TARGETID'])) {
  echo json_encode([
    'status' => 'invalid',
    'reason' => 'invalid authentication information',
    'errCode' => 10
  ]);
  exit;
}

$targetId = $_SERVER['HTTP_TARGETID'];
$res = getProfile($targetId);
if (!$res) {
  echo json_encode([
    'status' => 'ng',
    'reason' => 'Unknown user',
    'id' => $targetId,
    'errCode' => 20
  ]);
  exit;
}

// 友達状態は、ログイン認証が通った場合だけ返す
$friendStatus = null;
if (isset($_SERVER['HTTP_ID']) && isset($_SERVER['HTTP_TOKEN'])) {
  $mySecretId = idToSecretId($_SERVER['HTTP_ID']);
  $targetSecretId = idToSecretId($targetId);
  if ($mySecretId && $targetSecretId && authAccount($mySecretId, $_SERVER['HTTP_TOKEN'])) {
    $row = SQL(
      'select status from follow_list
       where (fromUserId = ? and toUserId = ?) or (fromUserId = ? and toUserId = ?)
       limit 1',
      [$targetSecretId, $mySecretId, $mySecretId, $targetSecretId]
    );
    if ($row) {
      $friendStatus = $row['status'];
    }
  }
}

echo json_encode([
  'status' => 'ok',
  'reason' => 'Thank you!',
  // 内部ID（secretId）は含めない
  'res' => $res,
  'id' => $targetId,
  'friendStatus' => $friendStatus
]);
