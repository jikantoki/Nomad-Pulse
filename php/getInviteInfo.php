<?php
require_once '../env.php'; //環境変数読み込み
require_once './settings.php'; //ルートディレクトリ読み込み
require_once DIR_ROOT . '/php/myAutoLoad.php'; //自動読み込み
require_once DIR_ROOT . '/php/functions/authAPIforUse.php'; //APIが有効かどうか自動判定
require_once DIR_ROOT . '/php/functions/authAccountforUse.php'; //ログイン状態が有効かどうか判定

/**
 * 自分の招待コード・使用状況・招待した人の一覧を返す
 * secretId は返さない（ユーザーIDと日付だけ）
 */

// $id / $secretId は authAccountforUse.php で認証済み
enforceRateLimit('getInviteInfo:' . $secretId, 60, 60);

$pdo = SQLConnect();
// 既存アカウントは初回取得時にここでコードが生成される
$myCode = ensureInviteCode($pdo, $secretId);

$stmt = $pdo->prepare('select createdAt from user_list where secretId = ?');
$stmt->execute([$secretId]);
$user = $stmt->fetch();
$accountCreatedAt = $user ? (int) $user['createdAt'] : 0;
$inputDeadline = $accountCreatedAt + INVITE_INPUT_WINDOW_SEC;

// 自分が使った招待コード（あれば）
$stmt = $pdo->prepare(
  'select i.code, i.createdAt as usedAt, i.rewardedAt, u.userId as inviterUserId
   from invite_list i
   left join user_list u on u.secretId = i.inviterSecretId
   where i.inviteeSecretId = ?'
);
$stmt->execute([$secretId]);
$used = $stmt->fetch();
$usedInvite = $used ? [
  'code' => $used['code'],
  'inviterUserId' => $used['inviterUserId'],
  'usedAt' => (int) $used['usedAt'],
  'rewarded' => $used['rewardedAt'] !== null,
] : null;

// 自分のコードを使ってくれた人の一覧（新しい順）
$stmt = $pdo->prepare(
  'select u.userId, u.createdAt as accountCreatedAt, i.createdAt as invitedAt, i.rewardedAt,
          coalesce(w.totalDistanceM, 0) as totalDistanceM
   from invite_list i
   left join user_list u on u.secretId = i.inviteeSecretId
   left join coin_wallet w on w.secretId = i.inviteeSecretId
   where i.inviterSecretId = ?
   order by i.createdAt desc
   limit 200'
);
$stmt->execute([$secretId]);
$invitees = [];
foreach ($stmt->fetchAll() as $row) {
  $invitees[] = [
    'userId' => $row['userId'],
    'accountCreatedAt' => (int) $row['accountCreatedAt'],
    'invitedAt' => (int) $row['invitedAt'],
    'totalDistanceM' => (int) $row['totalDistanceM'],
    'rewarded' => $row['rewardedAt'] !== null,
    'rewardedAt' => $row['rewardedAt'] === null ? null : (int) $row['rewardedAt'],
  ];
}

echo json_encode([
  'status' => 'ok',
  'code' => $myCode,
  'usedInvite' => $usedInvite,
  // 未使用かつ登録から1ヶ月以内だけ入力できる
  'canUseInviteCode' => $usedInvite === null && time() <= $inputDeadline,
  'inputDeadline' => $inputDeadline,
  'invitees' => $invitees,
  'bonusNew' => INVITE_BONUS_NEW,
  'bonusInviter' => INVITE_BONUS_INVITER,
  'rewardDistanceM' => INVITE_REWARD_DISTANCE_M,
]);
