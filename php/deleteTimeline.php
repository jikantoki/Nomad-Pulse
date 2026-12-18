<?php
require_once '../env.php'; //環境変数読み込み
require_once './settings.php'; //ルートディレクトリ読み込み
require_once DIR_ROOT . '/php/myAutoLoad.php'; //自動読み込み
require_once DIR_ROOT . '/php/functions/authAPIforUse.php'; //APIが有効かどうか自動判定
require_once DIR_ROOT . '/php/functions/authAccountforUse.php'; //ログイン状態が有効かどうか判定

/**
 * タイムライン全削除
 *
 * timeline_entry_list の自分の分だけを消す。
 * coin_credit_list（数えた距離）と coin_wallet（獲得済みコイン）は残すので、
 * 削除しても獲得済みコインは減らず、同じ移動を再記録しても二重に増えない。
 */

// $id / $secretId は authAccountforUse.php で認証済み
enforceRateLimit('deleteTimeline:' . $secretId, 10, 3600);

$stmt = SQLConnect()->prepare('delete from timeline_entry_list where secretId = ?');
$stmt->execute([$secretId]);

echo json_encode([
  'status' => 'ok',
  'deleted' => $stmt->rowCount(),
  'unixtime' => time(),
]);
