<?php

/**
 * 招待コード
 *
 * - 全アカウントに8文字の招待コードを持たせる（invite_code_list）。
 *   新規アカウントは作成時に、既存アカウントは初回取得時に生成する。
 * - 招待コードを使えるのは1アカウントにつき1回だけ（invite_list の主キー）、
 *   自分自身のコードは使えず、入力できるのは登録から1ヶ月以内だけ。
 * - 特典: 使った側（新規側）は即時 INVITE_BONUS_NEW コイン。
 *   招待した側は、使った側の採用済み累計移動距離（coin_wallet.totalDistanceM）が
 *   INVITE_REWARD_DISTANCE_M に到達した時点で INVITE_BONUS_INVITER コイン。
 *   判定は syncTimeline.php のコイン再計算時に行い、invite_list.rewardedAt の
 *   更新（未付与の行だけ）で二重付与を防ぐ。
 * - コインは coin_wallet.balance への加算で、移動距離分の earnedCoins とは混ぜない。
 *   付与の記録は invite_list（使用時刻・特典付与時刻）に残る。
 */

/** 招待コードを使った側（新規側）への即時特典コイン */
define('INVITE_BONUS_NEW', 1000);
/** 招待した側への特典コイン（相手が下の距離に到達した時点） */
define('INVITE_BONUS_INVITER', 2000);
/** 招待した側の特典が付く、相手の採用済み累計移動距離（メートル） */
define('INVITE_REWARD_DISTANCE_M', 10000);
/** 招待コードを入力できる期間（登録からこの秒数以内。約1ヶ月） */
define('INVITE_INPUT_WINDOW_SEC', 30 * 24 * 60 * 60);

/** 招待コードの文字集合（紛らわしい 0/O/1/I/L は除く） */
function inviteCodeAlphabet()
{
  return 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
}

/** 入力された招待コードを正規化する（大文字化・空白除去）。形式が違えば null */
function normalizeInviteCode($code)
{
  if (!is_string($code)) {
    return null;
  }
  $code = strtoupper(trim($code));
  if (!preg_match('/^[' . inviteCodeAlphabet() . ']{8}$/', $code)) {
    return null;
  }
  return $code;
}

/** ランダムな招待コードを1つ生成する（暗号論的乱数） */
function generateInviteCode()
{
  $alphabet = inviteCodeAlphabet();
  $code = '';
  for ($i = 0; $i < 8; $i++) {
    $code .= $alphabet[random_int(0, strlen($alphabet) - 1)];
  }
  return $code;
}

/**
 * 自分の招待コードを返す。無ければ生成して保存する
 * （既存アカウントは初回取得時にここで作られる）
 */
function ensureInviteCode($pdo, $secretId)
{
  $stmt = $pdo->prepare('select code from invite_code_list where secretId = ?');
  $stmt->execute([$secretId]);
  $row = $stmt->fetch();
  if ($row) {
    return $row['code'];
  }
  // コード衝突（UNIQUE違反）のときは作り直す
  for ($try = 0; $try < 10; $try++) {
    $code = generateInviteCode();
    $insert = $pdo->prepare(
      'insert ignore into invite_code_list (secretId, code, createdAt) values (?, ?, ?)'
    );
    $insert->execute([$secretId, $code, time()]);
    if ($insert->rowCount() > 0) {
      return $code;
    }
    // 同時リクエストで自分の分が先に作られていた場合
    $stmt->execute([$secretId]);
    $row = $stmt->fetch();
    if ($row) {
      return $row['code'];
    }
  }
  throw new RuntimeException('failed to generate invite code');
}

/** 招待コードの所有者（secretId）を返す。存在しなければ null */
function inviteCodeOwner($pdo, $code)
{
  $stmt = $pdo->prepare('select secretId from invite_code_list where code = ?');
  $stmt->execute([$code]);
  $row = $stmt->fetch();
  return $row ? $row['secretId'] : null;
}

/** 財布が無ければ作って、残高にコインを加算する（earnedCoins には触らない） */
function creditCoinBalance($pdo, $secretId, $coins)
{
  $pdo->prepare(
    'insert ignore into coin_wallet (secretId, balance, earnedCoins, totalDistanceM, updatedAt)
     values (?, 0, 0, 0, ?)'
  )->execute([$secretId, time()]);
  $pdo->prepare(
    'update coin_wallet set balance = balance + ?, updatedAt = ? where secretId = ?'
  )->execute([$coins, time(), $secretId]);
}

/**
 * 招待コードを使う。成功したら新規側特典を即時付与する。
 * トランザクションは呼び出し側で張ること（invite_list への挿入と付与を原子的にするため）。
 *
 * @return array{ok: bool, errCode?: int, reason?: string, bonusCoins?: int}
 */
function applyInviteCode($pdo, $inviteeSecretId, $rawCode)
{
  $code = normalizeInviteCode($rawCode);
  if ($code === null) {
    return ['ok' => false, 'errCode' => 4101, 'reason' => 'invalid invite code format'];
  }
  // 1アカウント1回だけ
  $stmt = $pdo->prepare('select inviteeSecretId from invite_list where inviteeSecretId = ?');
  $stmt->execute([$inviteeSecretId]);
  if ($stmt->fetch()) {
    return ['ok' => false, 'errCode' => 4102, 'reason' => 'invite code already used'];
  }
  // 入力できるのは登録から1ヶ月以内だけ
  $stmt = $pdo->prepare('select createdAt from user_list where secretId = ?');
  $stmt->execute([$inviteeSecretId]);
  $user = $stmt->fetch();
  if (!$user) {
    return ['ok' => false, 'errCode' => 4103, 'reason' => 'unknown account'];
  }
  if (time() > (int) $user['createdAt'] + INVITE_INPUT_WINDOW_SEC) {
    return ['ok' => false, 'errCode' => 4104, 'reason' => 'invite code input period has expired'];
  }
  $inviterSecretId = inviteCodeOwner($pdo, $code);
  if ($inviterSecretId === null) {
    return ['ok' => false, 'errCode' => 4105, 'reason' => 'invite code not found'];
  }
  if ($inviterSecretId === $inviteeSecretId) {
    return ['ok' => false, 'errCode' => 4106, 'reason' => 'cannot use your own invite code'];
  }
  $insert = $pdo->prepare(
    'insert ignore into invite_list (inviteeSecretId, inviterSecretId, code, createdAt, rewardedAt)
     values (?, ?, ?, ?, null)'
  );
  $insert->execute([$inviteeSecretId, $inviterSecretId, $code, time()]);
  if ($insert->rowCount() === 0) {
    // 同時リクエストで先に使われていた
    return ['ok' => false, 'errCode' => 4102, 'reason' => 'invite code already used'];
  }
  creditCoinBalance($pdo, $inviteeSecretId, INVITE_BONUS_NEW);
  return ['ok' => true, 'bonusCoins' => INVITE_BONUS_NEW];
}

/**
 * 招待された側の累計移動距離が条件に到達していたら、招待した側へ特典を付与する。
 * syncTimeline.php のコイン再計算時（トランザクション内）に呼ぶ。
 * rewardedAt が未設定の行だけを更新するので、再同期しても二重に付かない。
 *
 * @return bool 今回付与したら true
 */
function grantInviteRewardIfReached($pdo, $inviteeSecretId, $totalDistanceM)
{
  if ((int) $totalDistanceM < INVITE_REWARD_DISTANCE_M) {
    return false;
  }
  $stmt = $pdo->prepare(
    'select inviterSecretId from invite_list
     where inviteeSecretId = ? and rewardedAt is null'
  );
  $stmt->execute([$inviteeSecretId]);
  $row = $stmt->fetch();
  if (!$row) {
    return false;
  }
  $update = $pdo->prepare(
    'update invite_list set rewardedAt = ?
     where inviteeSecretId = ? and rewardedAt is null'
  );
  $update->execute([time(), $inviteeSecretId]);
  if ($update->rowCount() === 0) {
    return false;
  }
  creditCoinBalance($pdo, $row['inviterSecretId'], INVITE_BONUS_INVITER);
  return true;
}
