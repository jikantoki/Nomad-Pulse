/**
 * タイムラインデータのエクスポート
 *
 * - GPX：Googleマップ（マイマップ）や地図アプリ、GPSログ系アプリで開ける形式
 * - CSV：Excel などの表計算ソフトで開ける形式
 * - JSON：このアプリのデータそのもの（バックアップ用）
 *
 * Android では共有シートを開き、Web ではファイルをダウンロードする。
 */
import { Capacitor } from '@capacitor/core'
import { Directory, Encoding, Filesystem } from '@capacitor/filesystem'
import { Share } from '@capacitor/share'
import { normalizeTimeline, pathLengthM, type TimelineEntry } from '@/js/timeline'

export type TimelineExportFormat = 'gpx' | 'csv' | 'json'

/** 保存されているタイムラインを読み込む */
export async function loadTimelineFile (): Promise<TimelineEntry[]> {
  try {
    const file = await Filesystem.readFile({
      path: 'timeline.json',
      directory: Directory.Data,
      encoding: Encoding.UTF8,
    })
    return normalizeTimeline(JSON.parse(String(file.data)))
  } catch {
    return []
  }
}

const pad = (n: number) => String(n).padStart(2, '0')

/** 2026-12-08 19:15:00 形式（端末のタイムゾーン） */
function localDateTime (t: number): string {
  const d = new Date(t)
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}

function hm (t: number): string {
  const d = new Date(t)
  return `${d.getHours()}:${pad(d.getMinutes())}`
}

const XML_ESCAPE: Record<string, string> = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }

function escapeXml (s: string): string {
  // 古いWebViewでも動くよう replaceAll は使わない
  // eslint-disable-next-line unicorn/prefer-string-replace-all
  return s.replace(/[&<>"]/g, c => XML_ESCAPE[c]!)
}

function escapeCsv (s: string): string {
  // eslint-disable-next-line unicorn/prefer-string-replace-all
  return /[",\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s
}

function toGpx (entries: TimelineEntry[]): string {
  const lines: string[] = [
    '<?xml version="1.0" encoding="UTF-8"?>',
    '<gpx version="1.1" creator="NomadPulse" xmlns="http://www.topografix.com/GPX/1/1">',
    `  <metadata><name>NomadPulse タイムライン</name><time>${new Date().toISOString()}</time></metadata>`,
  ]
  // 滞在はウェイポイント
  for (const e of entries) {
    if (e.type !== 'stay') {
      continue
    }
    const name = `滞在 ${localDateTime(e.start).slice(0, 10)} ${hm(e.start)}〜${hm(e.end)}`
    lines.push(
      `  <wpt lat="${e.lat.toFixed(6)}" lon="${e.lng.toFixed(6)}">`,
      `    <time>${new Date(e.start).toISOString()}</time>`,
      `    <name>${escapeXml(name)}</name>`,
      e.address ? `    <desc>${escapeXml(e.address)}</desc>` : '',
      '  </wpt>',
    )
  }
  // 移動はトラック
  for (const e of entries) {
    if (e.type !== 'move') {
      continue
    }
    const name = `移動 ${localDateTime(e.start).slice(0, 10)} ${hm(e.start)}〜${hm(e.end)}`
    lines.push(`  <trk><name>${escapeXml(name)}</name><trkseg>`)
    for (const [lat, lng, t] of e.path) {
      lines.push(`    <trkpt lat="${lat.toFixed(6)}" lon="${lng.toFixed(6)}"><time>${new Date(t).toISOString()}</time></trkpt>`)
    }
    lines.push('  </trkseg></trk>')
  }
  lines.push('</gpx>')
  return lines.filter(l => l !== '').join('\n')
}

function toCsv (entries: TimelineEntry[]): string {
  const rows: string[][] = [['種類', '開始', '終了', '時間（分）', '緯度', '経度', '移動距離（m）', '住所']]
  for (const e of entries) {
    rows.push([
      e.type === 'stay' ? '滞在' : '移動',
      localDateTime(e.start),
      localDateTime(e.end),
      String(Math.round((e.end - e.start) / 60_000)),
      e.type === 'stay' ? e.lat.toFixed(6) : '',
      e.type === 'stay' ? e.lng.toFixed(6) : '',
      e.type === 'move' ? String(Math.round(pathLengthM(e.path))) : '',
      e.type === 'stay' ? (e.address ?? '') : '',
    ])
  }
  // Excelで文字化けしないようにBOMを付ける
  return '﻿' + rows.map(r => r.map(c => escapeCsv(c)).join(',')).join('\r\n')
}

function toJson (entries: TimelineEntry[]): string {
  return JSON.stringify({
    app: 'NomadPulse',
    type: 'timeline',
    version: 2,
    exportedAt: new Date().toISOString(),
    entries,
  }, null, 2)
}

const MIME: Record<TimelineExportFormat, string> = {
  gpx: 'application/gpx+xml',
  csv: 'text/csv',
  json: 'application/json',
}

/**
 * タイムラインをファイルにして共有（Web ではダウンロード）する
 * @returns 書き出した件数
 */
export async function exportTimeline (entries: TimelineEntry[], format: TimelineExportFormat): Promise<number> {
  let content: string
  switch (format) {
    case 'gpx': {
      content = toGpx(entries)
      break
    }
    case 'csv': {
      content = toCsv(entries)
      break
    }
    default: {
      content = toJson(entries)
    }
  }
  const now = new Date()
  const fileName = `nomadpulse-timeline-${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}-${pad(now.getHours())}${pad(now.getMinutes())}.${format}`

  if (Capacitor.getPlatform() === 'web') {
    const blob = new Blob([content], { type: MIME[format] })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = fileName
    document.body.append(a)
    a.click()
    a.remove()
    setTimeout(() => URL.revokeObjectURL(url), 10_000)
    return entries.length
  }

  const result = await Filesystem.writeFile({
    path: fileName,
    directory: Directory.Cache,
    encoding: Encoding.UTF8,
    data: content,
  })
  await Share.share({
    title: 'NomadPulse タイムライン',
    dialogTitle: 'タイムラインをエクスポート',
    files: [result.uri],
  })
  return entries.length
}
