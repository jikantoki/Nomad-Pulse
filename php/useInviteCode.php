<?php
require_once '../env.php'; //環境変数読み込み
require_once './settings.php'; //ルートディレクトリ読み込み
require_once DIR_ROOT . '/php/myAutoLoad.php'; //自動読み込み
require_once DIR_ROOT . '/php/functions/authAPIforUse.php'; //APIが有効かどうか自動判定
require_once DIR_ROOT . '/php/functions/authAccountforUse.php'; //ログイン状態が有効かどうか判定

/**
 * 招待コードを使う（登録から1ヶ月以内・1アカウント1回だけ）
 * 成功すると新規側特典 INVITE_BONUS_NEW コインが即時付与される。
 * コードはヘッダー invitecode で受け取る。
 */

// $id / $secretId は authAccountforUse.php で認証済み
// コード総当たり対策（ユーザーごと・IPごと）
enforceRateLimit('useInviteCode:user:' . $secretId, 10, 60 * 60);
enforceRateLimit('useInviteCode:ip:' . clientIp(), 30, 60 * 60);

if (!isset($_SERVER['HTTP_INVITECODE']) || $_SERVER['HTTP_INVITECODE'] === '') {
  echo json_encode([
    'status' => 'invalid',
    'reason' => 'invite code is required',
    'errCode' => 4100,
  ]);
  exit;
}

$pdo = SQLConnect();
$pdo->beginTransaction();
try {
  $result = applyInviteCode($pdo, $secretId, $_SERVER['HTTP_INVITECODE']);
  if (!$result['ok']) {
    $pdo->rollBack();
    echo json_encode([
      'status' => 'ng',
      'reason' => $result['reason'],
      'errCode' => $result['errCode'],
    ]);
    exit;
  }
  // 付与後の残高も返す（クライアント表示の更新用）
  $stmt = $pdo->prepare('select balance from coin_wallet where secretId = ?');
  $stmt->execute([$secretId]);
  $wallet = $stmt->fetch();
  $pdo->commit();
} catch (Throwable $e) {
  $pdo->rollBack();
  throw $e;
}

echo json_encode([
  'status' => 'ok',
  'bonusCoins' => $result['bonusCoins'],
  'balance' => $wallet ? (int) $wallet['balance'] : null,
]);
