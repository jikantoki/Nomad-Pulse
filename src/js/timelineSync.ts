/**
 * タイムラインのサーバー同期と移動距離コイン
 *
 * DB（サーバー）が正で、端末の timeline.json はキャッシュ／オフライン用。
 * ログイン中だけ同期し、ゲストは従来どおりローカルのみ（コインなし）。
 *
 * 複数端末ログイン時は「一日単位で移動距離の多い方の端末」がサーバー側で
 * 採用され、表示とコインは採用端末の分だけが対象になる。非採用端末の
 * ローカル記録は消さずに保持し、その日の距離で逆転すれば採用が切り替わる。
 * そのためローカル記録（自端末分）と、表示用の採用分キャッシュは分けて持つ。
 *
 * 変更検知は軽い署名方式：前回同期時の自端末エントリー署名（id→署名）を
 * localStorage に保持し、署名が変わった分だけ送る。初回は署名が無いので
 * ローカル全件が送られ、それがそのまま既存データの移行になる。
 * 前回あって今は無いIDは deletedIds として送る（滞在の統合や誤検知の
 * 取り消しで消えた行が、サーバーから復活しないようにするため）。
 */
import { Device } from '@capacitor/device'
import {
  entryDeviceShort,
  normalizeTimeline,
  setTimelineDeviceId,
  timelineDayKey,
  type TimelineEntry,
} from '@/js/timeline'

export interface CoinInfo {
  /** 使えるコイン残高 */
  balance: number
  /** 移動距離でこれまでに獲得した累計コイン */
  earnedCoins: number
  /** コイン計算の対象になった累計有効距離（メートル） */
  totalDistanceM: number
  /** 次の1コインまでの端数（メートル、0〜999） */
  remainderM: number
}

export interface LoginBonusInfo {
  /** 今回の同期で付与されたか（付与された時だけ知らせる） */
  granted: boolean
  coins: number
  /** 付与対象日（日本時間、YYYY-MM-DD） */
  date: string
}

/** 今回の同期で付与されたボーナス（付与時のみトースト通知する） */
export interface GrantedBonus {
  type: 'milestone' | 'daily' | 'weekly' | 'streak'
  label: string
  coins: number
}

/** ボーナスの進捗（コインページ表示用。判定はサーバー側） */
export interface BonusProgress {
  todayDistanceM: number
  weekStart: string
  weekDistanceM: number
  streakDays: number
  streakStart: string | null
  milestones: { km: number, coins: number, achieved: boolean }[]
  nextMilestone: { km: number, coins: number, achieved: boolean } | null
  title: {
    current: { km: number, title: string } | null
    next: { km: number, title: string } | null
  }
}

export interface TimelineSyncResult {
  /** サーバーから返ってきた採用端末のエントリー（差分＋採用が変わった日の全件） */
  serverEntries: TimelineEntry[]
  coin: CoinInfo | null
  /** 日付（YYYY-MM-DD、日本時間）→ 採用端末のID短縮 */
  adoptedDeviceByDay: Record<string, string>
  /** 前回同期から採用が変わった日（採用分キャッシュの入れ替え対象） */
  adoptedChangedDays: string[]
  /** 端末ID短縮 → 端末名 */
  deviceNames: Record<string, string>
  myDeviceShort: string
  /** 自端末の記録がある日のうち、採用されている日数／されていない日数 */
  adoptedDays: number
  notAdoptedDays: number
  loginBonus: LoginBonusInfo | null
  /** 今回の同期で付与されたボーナス一覧（無ければ空） */
  bonuses: GrantedBonus[]
  bonusProgress: BonusProgress | null
}

interface SyncState {
  signatures: Record<string, string>
  sinceUpdatedAt: number
  coin: CoinInfo | null
  adoptedDeviceByDay: Record<string, string>
  deviceNames: Record<string, string>
  adoptedDays: number
  notAdoptedDays: number
  bonusProgress: BonusProgress | null
}

/** 1リクエストで送る最大件数（サーバー上限500件より小さくする） */
const BATCH_SIZE = 200
const TIMEOUT_MS = 15_000
const DEVICE_ID_KEY = 'nomadPulseDeviceId'

/** この端末のID（UUID）。初回に生成して永続化する */
export function getDeviceId (): string {
  const stored = localStorage.getItem(DEVICE_ID_KEY)
  if (stored) {
    return stored
  }
  const deviceId = typeof crypto !== 'undefined' && 'randomUUID' in crypto
    ? crypto.randomUUID()
    : 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c: string) => {
        const r = Math.trunc(Math.random() * 16)
        return (c === 'x' ? r : (r & 0x3) | 0x8).toString(16)
      })
  localStorage.setItem(DEVICE_ID_KEY, deviceId)
  return deviceId
}

/** エントリーIDの接頭辞になる端末ID短縮（サーバー側と同じ作り方） */
export function getDeviceShort (): string {
  const short = getDeviceId().replace(/[^a-z0-9]/gi, '').toLowerCase().slice(0, 8)
  setTimelineDeviceId(short)
  return short
}

// 読み込み時点で端末IDをタイムライン側へ渡す
// （loadTimeline の normalizeTimeline が既存分に自端末IDを付与できるように）
try {
  getDeviceShort()
} catch {
  // localStorage が使えない環境では既定の接頭辞のままにする
}

let cachedDeviceName: string | null = null

/** 端末名（プラットフォーム／モデル名）。取れなければ null */
async function getDeviceName (): Promise<string | null> {
  if (cachedDeviceName !== null) {
    return cachedDeviceName || null
  }
  try {
    const info = await Device.getInfo()
    cachedDeviceName = [info.platform, info.model].filter(Boolean).join(' / ') || ''
  } catch {
    cachedDeviceName = ''
  }
  return cachedDeviceName || null
}

function stateKey (userId: string): string {
  return `timelineSync:${userId}`
}

function loadState (userId: string): SyncState {
  const empty: SyncState = {
    signatures: {},
    sinceUpdatedAt: 0,
    coin: null,
    adoptedDeviceByDay: {},
    deviceNames: {},
    adoptedDays: 0,
    notAdoptedDays: 0,
    bonusProgress: null,
  }
  try {
    const raw = localStorage.getItem(stateKey(userId))
    if (raw) {
      const parsed = JSON.parse(raw)
      return {
        signatures: parsed.signatures && typeof parsed.signatures === 'object' ? parsed.signatures : {},
        sinceUpdatedAt: Number(parsed.sinceUpdatedAt) || 0,
        coin: parsed.coin ?? null,
        adoptedDeviceByDay: parsed.adoptedDeviceByDay && typeof parsed.adoptedDeviceByDay === 'object'
          ? parsed.adoptedDeviceByDay
          : {},
        deviceNames: parsed.deviceNames && typeof parsed.deviceNames === 'object' ? parsed.deviceNames : {},
        adoptedDays: Number(parsed.adoptedDays) || 0,
        notAdoptedDays: Number(parsed.notAdoptedDays) || 0,
        bonusProgress: parsed.bonusProgress ?? null,
      }
    }
  } catch {
    // 壊れた状態は初回同期として扱う（全件アップロードで回復する）
  }
  return empty
}

function saveState (userId: string, state: SyncState) {
  try {
    localStorage.setItem(stateKey(userId), JSON.stringify(state))
  } catch (error) {
    console.error('タイムライン同期状態の保存に失敗しました', error)
  }
}

/** 前回同期時のコイン残高と採用状況（起動直後・コインページの初期表示用） */
export function getCachedSyncInfo (userId: string): {
  coin: CoinInfo | null
  adoptedDeviceByDay: Record<string, string>
  deviceNames: Record<string, string>
  adoptedDays: number
  notAdoptedDays: number
  bonusProgress: BonusProgress | null
} {
  const state = loadState(userId)
  return {
    coin: state.coin,
    adoptedDeviceByDay: state.adoptedDeviceByDay,
    deviceNames: state.deviceNames,
    adoptedDays: state.adoptedDays,
    notAdoptedDays: state.notAdoptedDays,
    bonusProgress: state.bonusProgress,
  }
}

/**
 * 同期状態をリセットする（タイムライン全削除のあと用）。
 * 署名・差分取得位置・採用情報だけ消し、コイン表示は残す。
 * 次回同期でサーバー側の残り（削除が失敗していた場合など）を取り直す。
 */
export function resetTimelineSyncState (userId: string) {
  const state = loadState(userId)
  saveState(userId, {
    signatures: {},
    sinceUpdatedAt: 0,
    coin: state.coin,
    adoptedDeviceByDay: {},
    deviceNames: state.deviceNames,
    adoptedDays: 0,
    notAdoptedDays: 0,
    bonusProgress: state.bonusProgress,
  })
}

/** エントリーの変更検知用署名（中身が変われば変わる軽い文字列） */
export function entrySignature (entry: TimelineEntry): string {
  if (entry.type === 'move') {
    const last = entry.path.at(-1)
    return [entry.end, entry.path.length, last?.[0] ?? 0, last?.[1] ?? 0, last?.[2] ?? 0].join(':')
  }
  return [entry.end, entry.samples, entry.lat.toFixed(6), entry.lng.toFixed(6), entry.address ?? ''].join(':')
}

/**
 * API認証＋アカウント認証ヘッダーでJSON POSTする
 * （sendAjaxWithAuth はform形式のため、JSONボディ用に fetch を使う。
 * apiid / apitoken / apipassword の取り方は mixins の sendAjaxWithAuth と同じ）
 */
async function postJson (path: string, userId: string, token: string, body: unknown): Promise<any> {
  const env = import.meta.env as any
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), TIMEOUT_MS)
  try {
    const res = await fetch(env.VUE_APP_API_HOST + path, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'apiid': env.VUE_APP_API_ID,
        'apitoken': env.VUE_APP_API_TOKEN,
        'apipassword': env.VUE_APP_API_ACCESSKEY,
        'id': userId,
        token,
      },
      body: JSON.stringify(body),
      signal: controller.signal,
    })
    const json = await res.json().catch(() => null)
    if (!res.ok || !json || json.status !== 'ok') {
      throw new Error(`timeline sync failed: ${path} status=${res.status} ${json?.reason ?? ''}`)
    }
    return json
  } finally {
    clearTimeout(timer)
  }
}

/**
 * 自端末のローカル分をサーバーへ送り、採用端末の差分とコイン残高を受け取る
 * 失敗時は例外を投げる（呼び出し側で記録し、次回同期で再試行する。
 * 署名は成功した分だけ更新されるので、送れなかった分は次回に送り直される）
 */
export async function syncTimeline (
  entries: TimelineEntry[],
  userId: string,
  token: string,
): Promise<TimelineSyncResult> {
  const myDeviceShort = getDeviceShort()
  const deviceName = await getDeviceName()
  const state = loadState(userId)
  // 送るのは自端末の記録だけ（表示用に混ざった他端末分は送らない）
  const ownEntries = entries.filter(e => entryDeviceShort(e.id) === myDeviceShort)
  const currentSignatures: Record<string, string> = {}
  for (const entry of ownEntries) {
    currentSignatures[entry.id] = entrySignature(entry)
  }
  const changed = ownEntries.filter(e => state.signatures[e.id] !== currentSignatures[e.id])
  const deletedIds = Object.keys(state.signatures).filter(id => !(id in currentSignatures))

  const serverEntries: TimelineEntry[] = []
  let coin: CoinInfo | null = state.coin
  let adoptedDeviceByDay = state.adoptedDeviceByDay
  let deviceNames = state.deviceNames
  let adoptedDays = state.adoptedDays
  let notAdoptedDays = state.notAdoptedDays
  let loginBonus: LoginBonusInfo | null = null
  const bonuses: GrantedBonus[] = []
  let bonusProgress: BonusProgress | null = state.bonusProgress
  const adoptedChangedDays = new Set<string>()
  let sinceUpdatedAt = state.sinceUpdatedAt

  // 変更が無くても1回は叩く（他端末の差分・採用状況・コイン残高を取りに行くため）
  const batches: TimelineEntry[][] = []
  for (let i = 0; i < changed.length; i += BATCH_SIZE) {
    batches.push(changed.slice(i, i + BATCH_SIZE))
  }
  if (batches.length === 0) {
    batches.push([])
  }

  let i = 0
  for (const batch of batches) {
    i++
    const json = await postJson('/syncTimeline.php', userId, token, {
      deviceId: getDeviceId(),
      deviceName,
      entries: batch,
      // 削除は最初のバッチでだけ送る
      deletedIds: i === 1 ? deletedIds : [],
      sinceUpdatedAt,
      knownAdopted: adoptedDeviceByDay,
    })
    serverEntries.push(...normalizeTimeline(json.entries ?? []))
    if (json.coin) {
      coin = json.coin as CoinInfo
    }
    if (json.adoptedDeviceByDay && typeof json.adoptedDeviceByDay === 'object'
      && !Array.isArray(json.adoptedDeviceByDay)) {
      adoptedDeviceByDay = json.adoptedDeviceByDay
    }
    if (json.deviceNames && typeof json.deviceNames === 'object' && !Array.isArray(json.deviceNames)) {
      deviceNames = json.deviceNames
    }
    for (const day of json.adoptedChangedDays ?? []) {
      adoptedChangedDays.add(day)
    }
    if (json.loginBonus && (loginBonus === null || json.loginBonus.granted)) {
      loginBonus = json.loginBonus as LoginBonusInfo
    }
    if (Array.isArray(json.bonuses)) {
      bonuses.push(...json.bonuses)
    }
    if (json.bonusProgress) {
      bonusProgress = json.bonusProgress as BonusProgress
    }
    adoptedDays = Number(json.adoptedDays) || 0
    notAdoptedDays = Number(json.notAdoptedDays) || 0
    // 次のバッチでは、今回の応答より後の差分だけ受け取る（同じ分を繰り返し受けない）
    sinceUpdatedAt = Number(json.serverTime) || sinceUpdatedAt
    // 成功した分だけ署名を進める
    for (const entry of batch) {
      state.signatures[entry.id] = currentSignatures[entry.id]!
    }
    if (i === 1) {
      for (const id of deletedIds) {
        delete state.signatures[id]
      }
    }
    state.sinceUpdatedAt = sinceUpdatedAt
    state.coin = coin
    state.adoptedDeviceByDay = adoptedDeviceByDay
    state.deviceNames = deviceNames
    state.adoptedDays = adoptedDays
    state.notAdoptedDays = notAdoptedDays
    state.bonusProgress = bonusProgress
    saveState(userId, state)
  }

  return {
    serverEntries,
    coin,
    adoptedDeviceByDay,
    adoptedChangedDays: [...adoptedChangedDays],
    deviceNames,
    myDeviceShort,
    adoptedDays,
    notAdoptedDays,
    loginBonus,
    bonuses,
    bonusProgress,
  }
}

/**
 * 採用分キャッシュにサーバー応答を反映する。
 * 採用が変わった日は、その日の古い採用分を捨ててから入れ替える
 * （逆転した日に、前の採用端末の記録が表示に残らないように）。
 */
export function mergeAdoptedEntries (
  cached: TimelineEntry[],
  result: TimelineSyncResult,
): TimelineEntry[] {
  const changedDays = new Set(result.adoptedChangedDays)
  const byId = new Map<string, TimelineEntry>()
  for (const entry of cached) {
    if (!changedDays.has(timelineDayKey(entry.start))) {
      byId.set(entry.id, entry)
    }
  }
  for (const entry of result.serverEntries) {
    byId.set(entry.id, entry)
  }
  return normalizeTimeline([...byId.values()])
}

/**
 * 表示用タイムラインを作る。
 * - 自端末の記録は、採用状況が不明な日（未同期・オフライン）と
 *   自端末が採用されている日だけ出す（非採用の日は採用端末の分を出す）
 * - 採用分キャッシュは、採用端末の分だけ出す
 * ローカル記録自体は消さないので、逆転すれば自端末分が表示に戻る。
 */
export function buildDisplayEntries (
  ownEntries: TimelineEntry[],
  adoptedCache: TimelineEntry[],
  adoptedDeviceByDay: Record<string, string>,
  myDeviceShort: string,
): TimelineEntry[] {
  const byId = new Map<string, TimelineEntry>()
  for (const entry of adoptedCache) {
    const day = timelineDayKey(entry.start)
    if (adoptedDeviceByDay[day] === entryDeviceShort(entry.id)) {
      byId.set(entry.id, entry)
    }
  }
  for (const entry of ownEntries) {
    const day = timelineDayKey(entry.start)
    const adopted = adoptedDeviceByDay[day]
    if (adopted === undefined || adopted === myDeviceShort) {
      // 自端末分はローカルの方が新しいので優先する
      byId.set(entry.id, entry)
    }
  }
  return normalizeTimeline([...byId.values()])
}

/** サーバー側のタイムラインを全削除する（獲得済みコインは残る） */
export async function deleteTimelineOnServer (userId: string, token: string): Promise<void> {
  await postJson('/deleteTimeline.php', userId, token, {})
  resetTimelineSyncState(userId)
}
