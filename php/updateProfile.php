<?php
require_once '../env.php'; //環境変数読み込み
require_once './settings.php'; //ルートディレクトリ読み込み
require_once DIR_ROOT . '/php/myAutoLoad.php'; //自動読み込み
require_once DIR_ROOT . '/php/functions/authAPIforUse.php'; //APIが有効かどうか自動判定
require_once DIR_ROOT . '/php/functions/authAccountforUse.php'; //ログイン状態が有効かどうか判定

/** アップロード画像の最大サイズ（バイト） */
define('MAX_IMAGE_BYTES', 5 * 1024 * 1024);

/**
 * Base64エンコードされた画像データを検証してサーバーに保存し、そのURLを返す
 * 実ファイル形式（PNG/JPEG）を中身で判定し、申告MIMEは信用しない。
 * https URL が渡された場合はそのまま返す。
 *
 * @return string|false 保存された画像の公開URL、失敗した場合は false
 */
function save_base64_image_to_server($base64_data)
{
  if (!is_string($base64_data) || $base64_data === '') {
    return false;
  }
  if (str_starts_with($base64_data, 'https://')) {
    // URLとして妥当で、長すぎないものだけ受け付ける
    if (strlen($base64_data) > 2048 || !filter_var($base64_data, FILTER_VALIDATE_URL)) {
      return false;
    }
    return $base64_data;
  }

  $encoded_image = $base64_data;
  if (preg_match('/^data:image\/(png|jpeg);base64,(.*)$/s', $base64_data, $matches)) {
    $encoded_image = $matches[2];
  }
  // Base64の時点で大きすぎるものはデコード前に弾く
  if (strlen($encoded_image) > MAX_IMAGE_BYTES * 1.4) {
    return false;
  }
  $decoded_image = base64_decode($encoded_image, true);
  if ($decoded_image === false || strlen($decoded_image) === 0
    || strlen($decoded_image) > MAX_IMAGE_BYTES) {
    return false;
  }

  // 実ファイル形式を中身で判定する
  $info = @getimagesizefromstring($decoded_image);
  if ($info === false) {
    return false;
  }
  $extensions = [IMAGETYPE_PNG => '.png', IMAGETYPE_JPEG => '.jpg'];
  if (!isset($extensions[$info[2]])) {
    return false;
  }
  $extension = $extensions[$info[2]];

  $upload_dir = 'uploads/';
  if (!is_dir($upload_dir) && !mkdir($upload_dir, 0755, true)) {
    error_log('Failed to create upload directory');
    return false;
  }
  $file_name = 'img_' . bin2hex(random_bytes(16)) . $extension;
  $file_path = $upload_dir . $file_name;
  if (file_put_contents($file_path, $decoded_image) === false) {
    error_log('Failed to write uploaded image');
    return false;
  }
  $base_url = 'https://' . $_SERVER['HTTP_HOST'] . dirname($_SERVER['PHP_SELF']) . '/' . $upload_dir;
  return $base_url . $file_name;
}

if (!isset($_SERVER['HTTP_ID'])) {
  echo json_encode([
    'status' => 'invalid',
    'reason' => 'invalid authentication information',
    'errCode' => 10
  ]);
  exit;
}

$id = $_SERVER['HTTP_ID'];
$secretId = idToSecretId($id);
if (!$secretId) {
  echo json_encode([
    'status' => 'ng',
    'reason' => 'unknown user',
    'errCode' => 20
  ]);
  exit;
}

// 送られてきた項目だけ更新する（部分更新で既存プロフィールを消さない）
$updates = [];
$response = ['status' => 'ok', 'id' => $id];

foreach (['icon', 'coverImg'] as $field) {
  if (isset($_POST[$field]) && $_POST[$field] !== '') {
    $url = save_base64_image_to_server($_POST[$field]);
    if ($url === false) {
      echo json_encode([
        'status' => 'invalid',
        'reason' => 'invalid image',
        'errCode' => 30
      ]);
      exit;
    }
    $updates[$field] = $url;
    $response[$field . 'Url'] = $url;
  }
}
if (isset($_POST['name'])) {
  $updates['name'] = mb_substr($_POST['name'], 0, 100);
}
if (isset($_POST['message'])) {
  $updates['message'] = mb_substr($_POST['message'], 0, 1000);
}

if ($updates) {
  $sets = [];
  $params = [];
  foreach ($updates as $column => $value) {
    $sets[] = sqlColumn($column) . ' = ?';
    $params[] = $value;
  }
  $params[] = $secretId;
  $stmt = SQLConnect()->prepare(
    'update user_profile_list set ' . implode(', ', $sets) . ' where secretId = ?'
  );
  $stmt->execute($params);
}

echo json_encode($response);
