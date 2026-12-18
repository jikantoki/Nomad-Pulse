/**
 * 招待コードのAPI呼び出し
 *
 * - 自分のコード・使用状況・招待した人の一覧: getInviteInfo.php
 * - コードを使う（登録から1ヶ月以内・1回だけ、新規側は即時1,000コイン）: useInviteCode.php
 * 認証ヘッダーの付け方は timelineSync.ts / mixins の sendAjaxWithAuth と同じ。
 */

export interface InviteInfo {
  /** 自分の招待コード（8文字） */
  code: string
  /** 自分が使った招待コード（未使用なら null） */
  usedInvite: {
    code: string
    inviterUserId: string | null
    usedAt: number
    rewarded: boolean
  } | null
  /** まだコードを入力できるか（未使用かつ登録から1ヶ月以内） */
  canUseInviteCode: boolean
  /** 入力期限（unixtime） */
  inputDeadline: number
  /** 自分のコードを使ってくれた人（新しい順。secretIdは含まれない） */
  invitees: {
    userId: string | null
    accountCreatedAt: number
    invitedAt: number
    totalDistanceM: number
    rewarded: boolean
    rewardedAt: number | null
  }[]
  /** 新規側の即時特典コイン */
  bonusNew: number
  /** 招待した側の特典コイン */
  bonusInviter: number
  /** 招待した側の特典が付く相手の累計移動距離（メートル） */
  rewardDistanceM: number
}

const TIMEOUT_MS = 15_000

async function postInviteApi (path: string, userId: string, token: string, extraHeaders: Record<string, string> = {}): Promise<any> {
  const env = import.meta.env as any
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), TIMEOUT_MS)
  try {
    const res = await fetch(env.VUE_APP_API_HOST + path, {
      method: 'POST',
      headers: {
        apiid: env.VUE_APP_API_ID,
        apitoken: env.VUE_APP_API_TOKEN,
        apipassword: env.VUE_APP_API_ACCESSKEY,
        id: userId,
        token,
        ...extraHeaders,
      },
      signal: controller.signal,
    })
    const json = await res.json().catch(() => null)
    if (!res.ok || !json) {
      throw new Error(`invite api failed: ${path} status=${res.status}`)
    }
    return json
  } finally {
    clearTimeout(timer)
  }
}

/** 自分の招待コードと招待状況を取得する */
export async function fetchInviteInfo (userId: string, token: string): Promise<InviteInfo> {
  const json = await postInviteApi('/getInviteInfo.php', userId, token)
  if (json.status !== 'ok') {
    throw new Error(`getInviteInfo failed: ${json.reason ?? json.status}`)
  }
  return json as InviteInfo
}

/**
 * 招待コードを使う。成功時は付与コインと付与後の残高を返す。
 * 失敗時はサーバーの errCode を持つ Error を投げる（表示文言は呼び出し側で決める）。
 */
export async function useInviteCode (
  userId: string,
  token: string,
  code: string,
): Promise<{ bonusCoins: number, balance: number | null }> {
  const json = await postInviteApi('/useInviteCode.php', userId, token, {
    invitecode: code.trim().toUpperCase(),
  })
  if (json.status !== 'ok') {
    const error = new Error(json.reason ?? 'useInviteCode failed') as Error & { errCode?: number }
    error.errCode = Number(json.errCode) || undefined
    throw error
  }
  return { bonusCoins: Number(json.bonusCoins) || 0, balance: json.balance ?? null }
}
