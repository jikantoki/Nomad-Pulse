/**
 * タイムライン（滞在・移動の記録）
 *
 * 位置情報を受け取るたびに addTimelinePoint() を呼ぶと、
 * 「滞在（stay）」と「移動（move）」を交互に並べた配列を更新する。
 *
 * GPSは止まっていても数十メートル揺れるので、
 * - 滞在地点から STAY_RADIUS_M 以上離れた位置が MOVE_CONFIRM_SAMPLES 回続いたら移動開始
 * - 移動中に STAY_RADIUS_M 以内に STAY_MIN_DURATION_MS 以上とどまったら滞在開始
 * - 移動後の滞在地点が元の滞在地点とほぼ同じなら、その移動は誤検知として取り消す
 * という判定で、同じ場所での行の増殖を防ぐ。
 */

/** 滞在とみなす半径（メートル） */
export const STAY_RADIUS_M = 100
/** 滞在から移動に切り替えるまでに必要な「半径外」の連続回数 */
export const MOVE_CONFIRM_SAMPLES = 3
/** 移動中にこの時間以上同じ場所にいたら滞在とみなす */
export const STAY_MIN_DURATION_MS = 3 * 60_000
/** これより短い移動は誤検知とみなす */
export const MIN_MOVE_DURATION_MS = 60_000
/** 移動経路に点を追加する最小間隔（メートル） */
export const PATH_MIN_STEP_M = 15
/** 記録がこれ以上途切れたら、移動経路をつながずに新しい滞在として扱う */
export const GAP_MS = 30 * 60_000

/** 経路の点 [緯度, 経度, 時刻(ms)] */
export type PathPoint = [number, number, number]

export interface TimelineStay {
  /** 決定的ID（`<端末ID短縮>-stay-<start>`）。サーバー同期・コイン付与のキー */
  id: string
  type: 'stay'
  /** 滞在地点の中心 */
  lat: number
  lng: number
  /** 開始・終了時刻（ms） */
  start: number
  end: number
  /** 中心座標の平均に使ったサンプル数 */
  samples: number
  /** 住所（ユーザーが調べたときだけ保存） */
  address?: string | null
}

export interface TimelineMove {
  /** 決定的ID（`<端末ID短縮>-move-<start>`）。サーバー同期・コイン付与のキー */
  id: string
  type: 'move'
  /** 最後の地点 */
  lat: number
  lng: number
  start: number
  end: number
  path: PathPoint[]
}

export type TimelineEntry = TimelineStay | TimelineMove

/**
 * エントリーIDは端末ID短縮＋種別＋開始時刻から決定的に作る。
 * 複数端末で同じ時刻に記録しても衝突せず、既存ローカル分も
 * その端末のIDでそのまま移行できる。
 * 端末IDは timelineSync.ts が起動時に setTimelineDeviceId() で渡す。
 */
let currentDeviceShort = 'local'

export function setTimelineDeviceId (deviceShort: string) {
  if (/^[a-z0-9]{4,16}$/.test(deviceShort)) {
    currentDeviceShort = deviceShort
  }
}

export function getTimelineDeviceId (): string {
  return currentDeviceShort
}

export function timelineEntryId (type: 'stay' | 'move', start: number, deviceShort = currentDeviceShort): string {
  return `${deviceShort}-${type}-${Math.trunc(start)}`
}

/** エントリーIDから端末ID短縮を取り出す（形式が合わなければ null） */
export function entryDeviceShort (id: string): string | null {
  const m = /^([a-z0-9]{4,16})-(stay|move)-[0-9]{1,16}$/.exec(id)
  return m ? m[1]! : null
}

/** 開始時刻の日本時間（Asia/Tokyo）の日付キー `YYYY-MM-DD`。端末採用判定の日単位 */
export function timelineDayKey (startMs: number): string {
  const d = new Date(startMs + 9 * 60 * 60 * 1000)
  const mm = String(d.getUTCMonth() + 1).padStart(2, '0')
  const dd = String(d.getUTCDate()).padStart(2, '0')
  return `${d.getUTCFullYear()}-${mm}-${dd}`
}

/** 2点間の距離（メートル、Haversine） */
export function distanceM (lat1: number, lng1: number, lat2: number, lng2: number): number {
  const R = 6_371_000
  const toRad = Math.PI / 180
  const dLat = (lat2 - lat1) * toRad
  const dLng = (lng2 - lng1) * toRad
  const a = Math.sin(dLat / 2) ** 2
    + Math.cos(lat1 * toRad) * Math.cos(lat2 * toRad) * Math.sin(dLng / 2) ** 2
  return 2 * R * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a))
}

/** 移動経路の合計距離（メートル） */
export function pathLengthM (path: PathPoint[]): number {
  let total = 0
  for (let i = 1; i < path.length; i++) {
    total += distanceM(path[i - 1]![0], path[i - 1]![1], path[i]![0], path[i]![1])
  }
  return total
}

function toTime (value: unknown): number {
  if (typeof value === 'number') {
    return value
  }
  if (typeof value === 'string') {
    // 旧形式は Date.toLocaleString()（例: 2026/12/8 19:15:00）
    const t = Date.parse(value)
    return Number.isNaN(t) ? Number.NaN : t
  }
  return Number.NaN
}

function newStay (lat: number, lng: number, start: number, end: number): TimelineStay {
  return { id: timelineEntryId('stay', start), type: 'stay', lat, lng, start, end, samples: 1, address: null }
}

/** 滞在の中心を、新しい位置で少しずつ平均する（最大100サンプル分の重み） */
function updateStayCenter (stay: TimelineStay, lat: number, lng: number) {
  const n = Math.min(stay.samples, 100)
  stay.lat = (stay.lat * n + lat) / (n + 1)
  stay.lng = (stay.lng * n + lng) / (n + 1)
  stay.samples = stay.samples + 1
}

/** 2つの滞在を1つにまとめる（a に b を吸収） */
function mergeStay (a: TimelineStay, b: TimelineStay) {
  const wa = Math.min(a.samples, 100)
  const wb = Math.min(b.samples, 100)
  a.lat = (a.lat * wa + b.lat * wb) / (wa + wb)
  a.lng = (a.lng * wa + b.lng * wb) / (wa + wb)
  a.samples = a.samples + b.samples
  a.start = Math.min(a.start, b.start)
  a.id = timelineEntryId('stay', a.start, entryDeviceShort(a.id) ?? currentDeviceShort)
  a.end = Math.max(a.end, b.end)
  a.address = a.address ?? b.address ?? null
}

/**
 * 保存されているデータを新形式に変換し、古い順に並べ、
 * 近い場所で連続している滞在をまとめる（旧バージョンで増えすぎた行を整理する）
 */
export function normalizeTimeline (raw: unknown): TimelineEntry[] {
  if (!Array.isArray(raw)) {
    return []
  }
  const entries: TimelineEntry[] = []
  for (const item of raw) {
    if (!item || typeof item !== 'object') {
      continue
    }
    const e = item as any
    const lat = Number(e.lat)
    const lng = Number(e.lng)
    const start = toTime(e.start ?? e.startTimestamp)
    const end = toTime(e.end ?? e.endTimestamp)
    if (!Number.isFinite(lat) || !Number.isFinite(lng) || Number.isNaN(start) || Number.isNaN(end)) {
      continue
    }
    // サーバーから来た他端末分はIDをそのまま保持し、旧形式・IDなしは自端末IDで付与する
    const existingShort = typeof e.id === 'string' ? entryDeviceShort(e.id) : null
    const deviceShort = existingShort && e.id === timelineEntryId(e.type === 'move' ? 'move' : 'stay', start, existingShort)
      ? existingShort
      : currentDeviceShort
    if (e.type === 'move' && Array.isArray(e.path)) {
      const path = (e.path as unknown[])
        .filter((p): p is PathPoint => Array.isArray(p) && p.length >= 3 && p.every(v => Number.isFinite(v)))
      if (path.length > 0) {
        entries.push({ id: timelineEntryId('move', start, deviceShort), type: 'move', lat, lng, start, end, path })
      }
      continue
    }
    entries.push({
      id: timelineEntryId('stay', start, deviceShort),
      type: 'stay',
      lat,
      lng,
      start,
      end: Math.max(start, end),
      samples: Number(e.samples) > 0 ? Number(e.samples) : 1,
      address: typeof e.address === 'string' ? e.address : null,
    })
  }
  entries.sort((a, b) => a.start - b.start)

  // 同じID（種別＋開始時刻）が重なったら、情報量の多い方（終了が遅い／経路が長い）を残す
  const byId = new Map<string, TimelineEntry>()
  for (const entry of entries) {
    const existing = byId.get(entry.id)
    if (!existing) {
      byId.set(entry.id, entry)
      continue
    }
    const score = (e: TimelineEntry) => e.end + (e.type === 'move' ? e.path.length : 0)
    if (score(entry) > score(existing)) {
      byId.set(entry.id, entry)
    }
  }
  // 古いWebViewでも動くよう toSorted は使わない
  // eslint-disable-next-line unicorn/no-array-sort
  const deduped = [...byId.values()].sort((a, b) => a.start - b.start)

  // 近くで連続している滞在をまとめる
  const result: TimelineEntry[] = []
  for (const entry of deduped) {
    const prev = result.at(-1)
    if (
      prev && prev.type === 'stay' && entry.type === 'stay'
      && entryDeviceShort(prev.id) === entryDeviceShort(entry.id)
      && distanceM(prev.lat, prev.lng, entry.lat, entry.lng) < STAY_RADIUS_M
    ) {
      mergeStay(prev, entry)
      continue
    }
    result.push(entry)
  }
  return result
}

/** 滞在中に「半径外」の位置が何回続いたか（アプリ実行中だけ保持） */
let outsideCount = 0

/**
 * 新しい位置をタイムラインに反映する
 * @returns 行の追加・削除など、構造が変わったら true（すぐ保存したほうがよい）
 */
export function addTimelinePoint (entries: TimelineEntry[], lat: number, lng: number, now = Date.now()): boolean {
  const last = entries.at(-1)

  // すでに記録済みの時刻以前の点は取り込まない
  // （ネイティブ側に溜まった点を二重に取り込んだときや、古い位置が遅れて届いたとき用）
  if (last && now <= last.end) {
    return false
  }

  // 初回
  if (!last) {
    entries.push(newStay(lat, lng, now, now))
    outsideCount = 0
    return true
  }

  // 長時間記録が途切れていた場合
  if (now - last.end > GAP_MS) {
    outsideCount = 0
    if (last.type === 'stay' && distanceM(last.lat, last.lng, lat, lng) < STAY_RADIUS_M) {
      last.end = now
      updateStayCenter(last, lat, lng)
      return false
    }
    entries.push(newStay(lat, lng, now, now))
    return true
  }

  if (last.type === 'stay') {
    return addPointToStay(entries, last, lat, lng, now)
  }
  return addPointToMove(entries, last, lat, lng, now)
}

function addPointToStay (entries: TimelineEntry[], stay: TimelineStay, lat: number, lng: number, now: number): boolean {
  const d = distanceM(stay.lat, stay.lng, lat, lng)
  if (d < STAY_RADIUS_M) {
    outsideCount = 0
    stay.end = now
    updateStayCenter(stay, lat, lng)
    return false
  }
  outsideCount++
  if (outsideCount < MOVE_CONFIRM_SAMPLES) {
    // まだ移動とは確定しない（GPSの一時的なズレかもしれない）
    return false
  }
  // 移動開始：滞在地点から現在地までを経路にする
  outsideCount = 0
  let moveStart = stay.end
  if (stay.end - stay.start < STAY_MIN_DURATION_MS) {
    // 記録開始直後などの短すぎる滞在は滞在扱いせず、移動の出発点にする
    entries.pop()
    moveStart = stay.start
  }
  entries.push({
    id: timelineEntryId('move', moveStart),
    type: 'move',
    lat,
    lng,
    start: moveStart,
    end: now,
    path: [[stay.lat, stay.lng, moveStart], [lat, lng, now]],
  })
  return true
}

function addPointToMove (entries: TimelineEntry[], move: TimelineMove, lat: number, lng: number, now: number): boolean {
  const lastPoint = move.path.at(-1)!
  if (distanceM(lastPoint[0], lastPoint[1], lat, lng) >= PATH_MIN_STEP_M) {
    move.path.push([lat, lng, now])
  }
  move.lat = lat
  move.lng = lng
  move.end = now

  // 経路の末尾のうち、現在地から半径内に収まっている部分を探す
  let k = move.path.length - 1
  while (k > 0) {
    const p = move.path[k - 1]!
    if (distanceM(p[0], p[1], lat, lng) >= STAY_RADIUS_M) {
      break
    }
    k--
  }
  const stayStart = move.path[k]![2]
  if (now - stayStart < STAY_MIN_DURATION_MS) {
    return false
  }

  // 一定時間同じ場所にいるので、滞在に切り替える
  const tail = move.path.slice(k)
  const stay = newStay(lat, lng, stayStart, now)
  stay.lat = tail.reduce((s, p) => s + p[0], 0) / tail.length
  stay.lng = tail.reduce((s, p) => s + p[1], 0) / tail.length
  stay.samples = tail.length
  move.path = move.path.slice(0, k + 1)
  move.end = stayStart
  move.lat = move.path.at(-1)![0]
  move.lng = move.path.at(-1)![1]

  // 移動前の滞在とほぼ同じ場所に戻ってきただけなら、移動は誤検知として取り消す
  const prev = entries.at(-2)
  if (prev && prev.type === 'stay' && distanceM(prev.lat, prev.lng, stay.lat, stay.lng) < STAY_RADIUS_M) {
    entries.pop()
    mergeStay(prev, stay)
    prev.end = now
    return true
  }
  // 1分未満の移動は、GPSの飛びなどによる誤検知として滞在に含める
  if (stayStart - move.start < MIN_MOVE_DURATION_MS) {
    entries.pop()
    stay.start = move.start
    stay.id = timelineEntryId('stay', stay.start, entryDeviceShort(move.id) ?? currentDeviceShort)
  }
  entries.push(stay)
  return true
}

/** 指定した期間（start以上・end未満、ms）にかかっているエントリーを返す */
export function entriesInRange (entries: TimelineEntry[], start: number, end: number): TimelineEntry[] {
  return entries.filter(e => e.start < end && e.end >= start)
}

/** 指定した日（0時～24時）にかかっているエントリーを返す */
export function entriesOfDay (entries: TimelineEntry[], day: Date): TimelineEntry[] {
  const start = new Date(day.getFullYear(), day.getMonth(), day.getDate()).getTime()
  return entriesInRange(entries, start, addDays(new Date(start), 1).getTime())
}

/** 日付を足し引きする（0時のまま。夏時間などがあっても日付単位でずれない） */
export function addDays (day: Date, days: number): Date {
  return new Date(day.getFullYear(), day.getMonth(), day.getDate() + days)
}

/** 経路の点を間引く（広い期間を地図に出すとき用。最初と最後の点は必ず残す） */
export function simplifyPath (path: PathPoint[], maxPoints: number): PathPoint[] {
  if (path.length <= maxPoints || maxPoints < 2) {
    return path
  }
  const step = (path.length - 1) / (maxPoints - 1)
  const result: PathPoint[] = []
  for (let i = 0; i < maxPoints; i++) {
    result.push(path[Math.round(i * step)]!)
  }
  return result
}

/** 記録がある日の一覧（0時のDate、新しい順） */
export function daysWithData (entries: TimelineEntry[]): Date[] {
  const keys = new Set<number>()
  for (const e of entries) {
    const d = new Date(e.start)
    const endDay = new Date(e.end)
    d.setHours(0, 0, 0, 0)
    endDay.setHours(0, 0, 0, 0)
    while (d.getTime() <= endDay.getTime()) {
      keys.add(d.getTime())
      d.setDate(d.getDate() + 1)
    }
  }
  // 古いWebViewでも動くよう toSorted は使わない
  // eslint-disable-next-line unicorn/no-array-sort
  return [...keys].sort((a, b) => b - a).map(t => new Date(t))
}
