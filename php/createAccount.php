<?php
//アカウント作成用
require_once '../env.php'; //環境変数読み込み
require_once './settings.php'; //ルートディレクトリ読み込み
require_once DIR_ROOT . '/php/myAutoLoad.php'; //自動読み込み
require_once DIR_ROOT . '/php/functions/authAPIforUse.php'; //APIが有効かどうか自動判定

if (
  !isset($_SERVER['HTTP_USERNAME']) ||
  !isset($_SERVER['HTTP_PASSWORD']) ||
  !isset($_SERVER['HTTP_MAILADDRESS'])
) {
  echo json_encode([
    'status' => 'invalid',
    'reason' => 'invalid authentication information',
    'errCode' => 10
  ]);
  exit;
}
if (
  $_SERVER['HTTP_USERNAME'] === '' ||
  $_SERVER['HTTP_PASSWORD'] === '' ||
  $_SERVER['HTTP_MAILADDRESS'] === ''
) {
  echo json_encode([
    'status' => 'invalid',
    'reason' => 'invalid authentication information',
    'errCode' => 11
  ]);
  exit;
}
enforceRateLimit('createAccount:ip:' . clientIp(), 5, 60 * 60);

$username = $_SERVER['HTTP_USERNAME'];
$password = $_SERVER['HTTP_PASSWORD'];
$mailAddress = $_SERVER['HTTP_MAILADDRESS'];

if (
  mb_strlen($username) > 64 ||
  preg_match('/[\s\x00-\x1F\x7F]/u', $username) ||
  !filter_var($mailAddress, FILTER_VALIDATE_EMAIL)
) {
  echo json_encode([
    'status' => 'invalid',
    'reason' => 'invalid username or mailaddress',
    'errCode' => 12
  ]);
  exit;
}

//論理桁数でカウントするためmb_strlenしない
$passwordLength = strlen($password);
if ($passwordLength < 8 || $passwordLength > 64) {
  echo json_encode([
    'status' => 'invalid',
    'reason' => 'invalid password',
    'errCode' => 20
  ]);
  exit;
}

// 招待コード（任意）。入力されていたら、作成前に存在を確認する
// （存在しないコードでアカウントだけ作られて、特典を取りこぼさないため）
$inviteCode = null;
if (isset($_SERVER['HTTP_INVITECODE']) && trim($_SERVER['HTTP_INVITECODE']) !== '') {
  $inviteCode = normalizeInviteCode($_SERVER['HTTP_INVITECODE']);
  if ($inviteCode === null || inviteCodeOwner(SQLConnect(), $inviteCode) === null) {
    echo json_encode([
      'status' => 'ng',
      'reason' => 'invite code not found',
      'errCode' => 4105
    ]);
    exit;
  }
  // コード総当たり対策（登録経由の試行も数える）
  enforceRateLimit('useInviteCode:ip:' . clientIp(), 30, 60 * 60);
}

$response = makeAccount($username, $password, $mailAddress);
if (!$response) {
  sendMail(
    $mailAddress,
    'アカウント作成完了のお知らせ',
    "
    <p>アカウントの作成が完了しました。</p>
    <br>
    <h3>ユーザー名: " . htmlspecialchars($username, ENT_QUOTES, 'UTF-8') . "</h3>
    <br>
    <p>引き続き Nomad Pulse をよろしくお願いいたします。</p>"
  );
  // 招待コードがあれば適用して、新規側特典を即時付与する
  $inviteBonusCoins = 0;
  if ($inviteCode !== null) {
    $newSecretId = idToSecretId($username);
    if ($newSecretId) {
      $pdo = SQLConnect();
      $pdo->beginTransaction();
      try {
        $inviteResult = applyInviteCode($pdo, $newSecretId, $inviteCode);
        if ($inviteResult['ok']) {
          $inviteBonusCoins = $inviteResult['bonusCoins'];
          $pdo->commit();
        } else {
          $pdo->rollBack();
        }
      } catch (Throwable $e) {
        $pdo->rollBack();
        throw $e;
      }
    }
  }
  //アカウント作れた
  echo json_encode([
    'status' => 'ok',
    'reason' => 'Thank you! Please check your mailbox!',
    'inviteBonusCoins' => $inviteBonusCoins
  ]);
} else {
  //既に存在しているとか
  echo json_encode([
    'status' => 'ng',
    'reason' => 'This account already exists',
    'errCode' => 30
  ]);
}
