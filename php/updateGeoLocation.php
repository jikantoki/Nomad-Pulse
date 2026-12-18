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

/**
 * 位置情報の保存は共通処理に集約する
 * （数値・範囲の検証とプリペアドステートメント化済み。
 * 通常の地図表示中は getMyFriendList.php との送受信統合で送られ、
 * このエンドポイントはネイティブ側のバックグラウンド送信が使う）
 */
$updated = false;
if ($secretId) {
  $updated = updateLocationFromHeaders(SQLConnect(), $secretId);
}

echo json_encode([
  'status' => $updated ? 'ok' : 'invalid',
  'id' => $id,
  'unixtime' => time(),
]);
