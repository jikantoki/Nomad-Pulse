<?php
//ファンクション自動読み込み
//env.phpとsettings.phpは読み込まれている前提
require_once DIR_ROOT . '/vendor/autoload.php';
require_once DIR_ROOT . '/php/functions/authAccount.php';
require_once DIR_ROOT . '/php/functions/authAPI.php';
require_once DIR_ROOT . '/php/functions/database.php';
require_once DIR_ROOT . '/php/functions/locationUpdate.php';
require_once DIR_ROOT . '/php/functions/invite.php';
require_once DIR_ROOT . '/php/functions/coinBonus.php';
require_once DIR_ROOT . '/php/functions/functions.php';
require_once DIR_ROOT . '/php/functions/mailFunctions.php';
require_once DIR_ROOT . '/php/functions/push.php';

// 想定外の例外でもSQL文や詳細を漏らさず、定型JSONで返す
set_exception_handler(function ($e) {
  error_log('uncaught: ' . $e->getMessage());
  if (!headers_sent()) {
    http_response_code(500);
    header('Content-Type: application/json');
  }
  echo json_encode([
    'status' => 'error',
    'reason' => 'internal server error',
    'errCode' => 5000
  ]);
});
