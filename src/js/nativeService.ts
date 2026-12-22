/**
 * Androidのネイティブ位置情報サービスとの連携
 *
 * タスクキル後や端末起動直後（WebViewが動いていない間）は、
 * ネイティブのサービスが直接サーバーへ位置情報を送信する。
 * そのために必要なログイン情報と位置情報共有の設定を、ネイティブ側へ同期しておく。
 */
import { Capacitor, type PluginListenerHandle, registerPlugin } from '@capacitor/core'
import { useMyProfileStore } from '@/stores/myProfile'
import { useSettingsStore } from '@/stores/settings'

/** ネイティブの位置情報サービスが取得した位置 */
export interface NativeLocation {
  latitude: number
  longitude: number
  accuracy: number
  /** 取得時刻（ms） */
  time: number
  provider: string
}

/** ネイティブ側に溜まったタイムライン用の位置（アプリが止まっている間の記録） */
export interface NativeTimelinePoint {
  latitude: number
  longitude: number
  /** 取得時刻（ms） */
  time: number
}

interface NomadPulseNativePlugin {
  syncConfig: (options: {
    guest: boolean
    userId: string
    userToken: string
    apiId: string
    apiToken: string
    apiPassword: string
    apiUrl: string
    smartLocation: boolean
    pause: boolean
    shareTimeEnabled: boolean
    shareTimeStartHour: number
    shareTimeStartMin: number
    shareTimeEndHour: number
    shareTimeEndMin: number
    shareLocationEnabled: boolean
    shareLocationCenterLat: number
    shareLocationCenterLng: number
    shareLocationDistance: number
  }) => Promise<{ serviceStarted: boolean }>
  startService: () => Promise<{ serviceStarted: boolean }>
  isIgnoringBatteryOptimizations: () => Promise<{ ignoring: boolean }>
  openBatteryOptimizationSettings: () => Promise<{ ignoring: boolean, opened: boolean }>
  setSystemBarsStyle: (options: { backgroundColor: string, dark: boolean }) => Promise<void>
  getLastLocation: () => Promise<{ location?: NativeLocation }>
  getTimelinePoints: () => Promise<{ points: NativeTimelinePoint[] }>
  clearTimelinePoints: (options: { upTo: number }) => Promise<void>
  markSent: () => Promise<void>
  addListener: (eventName: 'location', listener: (location: NativeLocation) => void) => Promise<PluginListenerHandle>
}

const NomadPulseNative = registerPlugin<NomadPulseNativePlugin>('NomadPulseNative')

const isAndroid = () => Capacitor.getPlatform() === 'android'

/** 最後にネイティブ側へ送った内容（変化がなければ送らない） */
let lastSynced = ''

/** 現在のログイン情報と設定をネイティブ側へ送る */
export async function syncNativeServiceConfig (force = false) {
  if (!isAndroid()) {
    return
  }
  const config = buildConfig()
  const json = JSON.stringify(config)
  if (!force && json === lastSynced) {
    return
  }
  try {
    await NomadPulseNative.syncConfig(config)
    lastSynced = json
  } catch (error) {
    console.error('syncNativeServiceConfig failed', error)
  }
}

function buildConfig () {
  const myProfile = useMyProfileStore()
  const settings = useSettingsStore()
  const env = import.meta.env as any
  const location = settings.location
  return {
    guest: myProfile.guest !== false,
    userId: myProfile.userId ?? '',
    userToken: myProfile.userToken ?? '',
    apiId: env.VUE_APP_API_ID ?? '',
    apiToken: env.VUE_APP_API_TOKEN ?? '',
    apiPassword: env.VUE_APP_API_ACCESSKEY ?? '',
    // APIホストは .env の VUE_APP_API_HOST に一本化する（旧 api.nomadpulse.enoki.xyz は
    // Cloudflare移行で2階層サブドメインの証明書が効かず使えないため api-nomadpulse へ移行）
    apiUrl: `${(env.VUE_APP_API_HOST ?? 'https://api-nomadpulse.enoki.xyz').replace(/\/$/, '')}/updateGeoLocation.php`,
    smartLocation: settings.developerOptions.locationMode !== 'legacy',
    pause: !!location.pause,
    shareTimeEnabled: !!location.shareTime.enabled,
    shareTimeStartHour: Number(location.shareTime.start.hour) || 0,
    shareTimeStartMin: Number(location.shareTime.start.min) || 0,
    shareTimeEndHour: Number(location.shareTime.end.hour) || 0,
    shareTimeEndMin: Number(location.shareTime.end.min) || 0,
    shareLocationEnabled: !!location.shareLocation.enabled,
    shareLocationCenterLat: Number(location.shareLocation.centerLatlng[0]) || 0,
    shareLocationCenterLng: Number(location.shareLocation.centerLatlng[1]) || 0,
    shareLocationDistance: Number(location.shareLocation.distance) || 0,
  }
}

/** ネイティブの位置情報サービスを起動する（位置情報の権限を許可した直後など） */
export async function startNativeService () {
  if (!isAndroid()) {
    return
  }
  try {
    await NomadPulseNative.startService()
  } catch (error) {
    console.error('startNativeService failed', error)
  }
}

/**
 * Nomad Pulse だけのバッテリー最適化を無効にする画面を開く（Android専用）
 * 画面から戻ってきたときに「制限なし」になっていれば true を返す
 * Android以外・失敗時は null を返すので、呼び出し側で従来の設定画面を開くこと
 */
export async function openBatteryOptimizationSettings (): Promise<boolean | null> {
  if (!isAndroid()) {
    return null
  }
  try {
    const result = await NomadPulseNative.openBatteryOptimizationSettings()
    return result.ignoring
  } catch (error) {
    console.error('openBatteryOptimizationSettings failed', error)
    return null
  }
}

/** Nomad Pulse のバッテリー最適化が無効（制限なし）になっているか（Android以外は null） */
export async function isIgnoringBatteryOptimizations (): Promise<boolean | null> {
  if (!isAndroid()) {
    return null
  }
  try {
    const result = await NomadPulseNative.isIgnoringBatteryOptimizations()
    return result.ignoring
  } catch {
    return null
  }
}

/**
 * ステータスバー・ナビゲーションバーの裏の色とアイコンの色をテーマに合わせる（Android専用）
 * @param backgroundColor '#RRGGBB'
 * @param dark ダークテーマなら true（アイコンが白くなる）
 */
export async function setSystemBarsStyle (backgroundColor: string, dark: boolean) {
  if (!isAndroid()) {
    return
  }
  try {
    await NomadPulseNative.setSystemBarsStyle({ backgroundColor, dark })
  } catch (error) {
    console.error('setSystemBarsStyle failed', error)
  }
}

/**
 * ネイティブの位置情報サービスから位置を受け取る（Android専用）
 * すぐに最後の位置を1回通知し、以降は新しい位置を取得するたびに通知する
 * @returns 受信をやめる関数
 */
export async function watchNativeLocation (callback: (location: NativeLocation) => void): Promise<() => void> {
  if (!isAndroid()) {
    return () => {}
  }
  let handle: PluginListenerHandle | null = null
  try {
    handle = await NomadPulseNative.addListener('location', callback)
    const last = await NomadPulseNative.getLastLocation()
    if (last.location) {
      callback(last.location)
    }
  } catch (error) {
    console.error('watchNativeLocation failed', error)
  }
  return () => {
    handle?.remove()
  }
}

/**
 * ネイティブ側に溜まったタイムライン用の位置を古い順に受け取る（Android専用）
 * ここでは消えないので、取り込んで保存できたら clearNativeTimelinePoints で消すこと
 */
export async function fetchNativeTimelinePoints (): Promise<NativeTimelinePoint[]> {
  if (!isAndroid()) {
    return []
  }
  try {
    const result = await NomadPulseNative.getTimelinePoints()
    return Array.isArray(result.points) ? result.points : []
  } catch (error) {
    console.error('fetchNativeTimelinePoints failed', error)
    return []
  }
}

/** 指定時刻までの、ネイティブ側に溜まったタイムライン用の位置を消す（Android専用） */
export async function clearNativeTimelinePoints (upTo: number) {
  if (!isAndroid()) {
    return
  }
  try {
    await NomadPulseNative.clearTimelinePoints({ upTo })
  } catch (error) {
    console.error('clearNativeTimelinePoints failed', error)
  }
}

/**
 * Vue側が位置情報の送信に成功したことをネイティブ側に伝える（Android専用）
 * これが一定時間届かないと、ネイティブの位置情報サービスが代わりに送信する
 */
export function markLocationSentByWeb () {
  if (!isAndroid()) {
    return
  }
  NomadPulseNative.markSent().catch(() => {})
}

let watching = false

/**
 * ログイン情報・設定が変わるたびにネイティブ側へ同期する
 * App.vue の mounted で1回だけ呼ぶ
 */
export function watchNativeServiceConfig () {
  if (!isAndroid() || watching) {
    return
  }
  watching = true
  const myProfile = useMyProfileStore()
  const settings = useSettingsStore()
  let timer: ReturnType<typeof setTimeout> | null = null
  /** 連続した変更をまとめて1回だけ同期する */
  const schedule = () => {
    if (timer) {
      clearTimeout(timer)
    }
    timer = setTimeout(() => {
      timer = null
      syncNativeServiceConfig()
    }, 500)
  }
  myProfile.$subscribe(schedule, { detached: true })
  settings.$subscribe(schedule, { detached: true })
  syncNativeServiceConfig(true)
}
