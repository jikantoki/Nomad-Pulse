<?php
require_once '../env.php'; //環境変数読み込み
require_once './settings.php'; //ルートディレクトリ読み込み
require_once DIR_ROOT . '/php/myAutoLoad.php'; //自動読み込み
require_once DIR_ROOT . '/php/functions/authAPIforUse.php'; //APIが有効かどうか自動判定
require_once DIR_ROOT . '/php/functions/authAccountforUse.php'; //ログイン状態が有効かどうか判定

if (
  !isset($_SERVER['HTTP_TARGETID']) ||
  !isset($_SERVER['HTTP_FRIENDACCEPT'])
) {
  echo json_encode([
    'status' => 'invalid',
    'reason' => 'invalid authentication information',
    'errCode' => 10
  ]);
  exit;
}

$myId = $_SERVER['HTTP_ID'];
$targetId = $_SERVER['HTTP_TARGETID'];
$accept = $_SERVER['HTTP_FRIENDACCEPT'] === 'true';

$mySecretId = idToSecretId($myId);
$targetSecretId = idToSecretId($targetId);
if (!$mySecretId || !$targetSecretId) {
  echo json_encode([
    'status' => 'ng',
    'reason' => 'unknown user',
    'errCode' => 20
  ]);
  exit;
}

$unixtime = time();
$pdo = SQLConnect();

if ($accept) {
  // 自分宛ての申請中（status='request'）のものだけ承認できる
  $stmt = $pdo->prepare(
    "update follow_list set status = 'friend', unixtime = ?
     where fromUserId = ? and toUserId = ? and status = 'request'"
  );
  $stmt->execute([$unixtime, $targetSecretId, $mySecretId]);
  if ($stmt->rowCount() === 0) {
    echo json_encode([
      'status' => 'ng',
      'reason' => 'no pending request',
      'errCode' => 30
    ]);
    exit;
  }
  $toMailaddress = SQLfind('user_mail_list', 'secretId', $targetSecretId);
  if ($toMailaddress) {
    $safeMyId = htmlspecialchars($myId, ENT_QUOTES, 'UTF-8');
    sendMail($toMailaddress['mailAddress'], '友達申請リクエスト承認のお知らせ', "
  <p>{$safeMyId}が友達申請を承認しました。</p>
  <br>
  <p>アプリを開いて、位置情報を見てみよう！</p>
  ");
  }
} else {
  // 拒否・解除は、申請中か友達成立済みの関係だけ消せる
  $stmt = $pdo->prepare(
    "delete from follow_list
     where ((fromUserId = ? and toUserId = ?) or (fromUserId = ? and toUserId = ?))
       and status in ('request', 'friend')"
  );
  $stmt->execute([$targetSecretId, $mySecretId, $mySecretId, $targetSecretId]);
}

echo json_encode([
  'status' => 'ok',
  'reason' => 'Thank you!',
  'friendStatus' => $accept
]);
