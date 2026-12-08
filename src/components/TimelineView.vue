<template lang="pug">
.timeline-view
  //-- 日付の切り替え --
  .day-nav
    v-btn(
      icon="mdi-chevron-left"
      variant="text"
      :disabled="!canPrev"
      @click="goPrev"
      )
    .day-label(
      v-ripple
      @click="openCalendar"
      )
      p.date
        v-icon.mr-1(size="18") mdi-calendar-month-outline
        | {{ rangeLabel }}
      p.summary(v-if="rangeEntries.length")
        | 滞在 {{ stayCount }}か所
        template(v-if="moveDistance > 0") ・移動 {{ formatDistance(moveDistance) }}
      p.summary(v-else) 記録なし
    v-btn(
      icon="mdi-chevron-right"
      variant="text"
      :disabled="!canNext"
      @click="goNext"
      )
  //-- 期間の切り替えと「今日に戻る」 --
  .period-bar
    v-btn-toggle(
      v-model="mode"
      mandatory
      density="compact"
      variant="outlined"
      divided
      color="primary"
      )
      v-btn(
        v-for="p of periods"
        :key="p.value"
        :value="p.value"
        size="small"
        ) {{ p.label }}
    v-spacer
    v-btn(
      v-if="!isTodaySelected"
      size="small"
      variant="tonal"
      color="primary"
      prepend-icon="mdi-calendar-today"
      @click="goToday"
      ) 今日に戻る
  //-- 地図 --
  .map-wrap
    LMap(
      v-if="rangeEntries.length"
      :zoom="15"
      :center="initialCenter"
      :use-global-leaflet="false"
      :options="{ zoomControl: false, attributionControl: true, preferCanvas: true }"
      style="height: 100%; width: 100%"
      @ready="onMapReady"
      )
      LTileLayer(
        url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
        attribution='&copy; <a href="https://www.openstreetmap.org/copyright" target="_blank">OpenStreetMap</a> contributors'
      )
      //- 移動経路
      LPolyline(
        v-for="m of mapMoves"
        :key="m.key"
        :lat-lngs="m.latLngs"
        :color="selectedKey === m.key ? '#ff5722' : '#1e88e5'"
        :weight="selectedKey === m.key ? 6 : (mode === 'day' ? 4 : 3)"
        :opacity="selectedKey === null || selectedKey === m.key ? 0.85 : 0.35"
        )
      //- 1日表示：番号付きの滞在地点
      template(v-if="mode === 'day'")
        LMarker(
          v-for="item of dayStays"
          :key="'stay-' + item.entry.start"
          :lat-lng="[item.entry.lat, item.entry.lng]"
          @click="select(item)"
          )
          LIcon(
            :icon-size="[28, 28]"
            :icon-anchor="[14, 14]"
            class-name="timeline-stay-icon"
            )
            .stay-badge(:class="{ selected: selectedKey === item.key }") {{ item.no }}
      //- 期間表示：同じ場所の滞在をまとめた円
      template(v-else)
        LCircleMarker(
          v-for="spot of staySpots"
          :key="spot.key"
          :lat-lng="[spot.lat, spot.lng]"
          :radius="spot.radius"
          color="#ffffff"
          :weight="2"
          fill-color="#1e88e5"
          :fill-opacity="0.85"
          )
          LTooltip {{ spot.count }}回・合計{{ formatDuration(spot.duration) }}
    .no-data(v-else)
      v-icon(size="48") mdi-map-marker-off-outline
      p {{ mode === 'day' ? 'この日の記録はありません' : 'この期間の記録はありません' }}
  //-- 一覧 --
  .list(ref="list")
    //- 1日表示：滞在と移動
    template(v-if="mode === 'day'")
      .item(
        v-for="item of dayItems"
        :key="item.key"
        v-ripple
        :class="[item.entry.type, { selected: selectedKey === item.key }]"
        @click="select(item)"
        )
        .time
          p {{ formatTime(item.entry.start) }}
        .rail
          .dot(v-if="item.entry.type === 'stay'") {{ item.no }}
          .icon(v-else)
            v-icon(size="18") {{ moveIcon(item.entry) }}
        .body
          template(v-if="item.entry.type === 'stay'")
            p.title
              | 滞在
              span.now(v-if="item.ongoing") 現在地
            p.sub {{ formatTime(item.entry.start) }} 〜 {{ item.ongoing ? '現在' : formatTime(item.entry.end) }}（{{ formatDuration(item.entry.end - item.entry.start) }}）
            p.address(v-if="item.entry.address") {{ item.entry.address }}
            p.address.loading(v-else-if="loadingAddressKey === item.key") 住所を調べています...
            v-btn.address-button(
              v-else
              size="small"
              variant="tonal"
              color="#1e88e5"
              prepend-icon="mdi-map-search-outline"
              @click.stop="lookupAddress(item)"
              ) 住所を調べる
          template(v-else)
            p.title
              | {{ moveLabel(item.entry) }}
              span.now(v-if="item.ongoing") 移動中
            p.sub {{ formatDistance(item.distance) }}・{{ formatDuration(item.entry.end - item.entry.start) }}
      p.empty(v-if="!dayItems.length") 記録がありません。アプリを開いている間、または位置情報サービスが動いている間に記録されます。
    //- 期間表示：日ごとのまとめ
    template(v-else)
      .day-row(
        v-for="d of daySummaries"
        :key="d.time"
        v-ripple
        @click="openDay(d.day)"
        )
        .date-box(:class="{ sunday: d.day.getDay() === 0, saturday: d.day.getDay() === 6 }")
          p.md {{ d.day.getMonth() + 1 }}/{{ d.day.getDate() }}
          p.week {{ weekName(d.day) }}
        .body
          p.title
            | 滞在 {{ d.stays }}か所
            template(v-if="d.distance > 0") ・移動 {{ formatDistance(d.distance) }}
          p.sub {{ formatClock(d.first) }} 〜 {{ formatClock(d.last) }}
        v-icon.chevron mdi-chevron-right
      p.empty(v-if="!daySummaries.length") この期間の記録はありません
  //-- カレンダー --
  v-dialog(
    v-model="calendarDialog"
    max-width="380"
    )
    v-card
      v-date-picker(
        v-model="calendarValue"
        title="日付を選択"
        :max="today"
        :allowed-dates="isAllowedDate"
        show-adjacent-months
        width="100%"
        )
      v-card-actions
        v-btn(
          variant="text"
          prepend-icon="mdi-calendar-today"
          @click="calendarDialog = false; goToday()"
          ) 今日
        v-spacer
        v-btn(
          variant="text"
          @click="calendarDialog = false"
          ) キャンセル
        v-btn(
          variant="flat"
          color="primary"
          @click="pickCalendarDate"
          ) 表示
</template>

<script lang="ts">
  import type { PropType } from 'vue'
  import { LCircleMarker, LIcon, LMap, LMarker, LPolyline, LTileLayer, LTooltip } from '@vue-leaflet/vue-leaflet'
  import { markRaw } from 'vue'
  import {
    addDays,
    daysWithData,
    entriesInRange,
    pathLengthM,
    simplifyPath,
    type TimelineEntry,
    type TimelineMove,
    type TimelineStay,
  } from '@/js/timeline'
  import 'leaflet/dist/leaflet.css'

  export interface DayItem {
    key: string
    entry: TimelineEntry
    /** 滞在の通し番号（1から） */
    no: number
    /** 移動距離（メートル） */
    distance: number
    /** 今まさに続いているエントリーか */
    ongoing: boolean
  }

  type Mode = 'day' | 'week' | 'month' | 'year'

  const WEEK = ['日', '月', '火', '水', '木', '金', '土']
  /** 期間表示で地図に出す経路の点の合計の上限（重くならないように間引く） */
  const MAX_RANGE_PATH_POINTS = 20_000

  function startOfToday (): Date {
    const d = new Date()
    d.setHours(0, 0, 0, 0)
    return d
  }

  export default {
    name: 'TimelineView',
    components: { LCircleMarker, LIcon, LMap, LMarker, LPolyline, LTileLayer, LTooltip },
    props: {
      /** タイムラインデータ（古い順） */
      entries: {
        type: Array as PropType<TimelineEntry[]>,
        required: true,
      },
      /** 住所を取得する関数（外部APIを使うので、押されたときだけ呼ぶ） */
      getAddress: {
        type: Function as PropType<(lat: number, lng: number) => Promise<string | null>>,
        required: true,
      },
    },
    emits: ['address'],
    data () {
      return {
        mode: 'day' as Mode,
        periods: [
          { value: 'day' as Mode, label: '1日' },
          { value: 'week' as Mode, label: '1週間' },
          { value: 'month' as Mode, label: '1ヶ月' },
          { value: 'year' as Mode, label: '1年' },
        ],
        /** 表示している期間の最終日（0時） */
        selectedDay: startOfToday(),
        today: startOfToday(),
        selectedKey: null as string | null,
        loadingAddressKey: null as string | null,
        calendarDialog: false,
        calendarValue: startOfToday() as Date | null,
        map: null as any,
        now: Date.now(),
      }
    },
    computed: {
      days (): Date[] {
        return daysWithData(this.entries)
      },
      /** 記録がある日（カレンダーで選べる日の判定用） */
      dayKeys (): Set<number> {
        return new Set(this.days.map(d => d.getTime()))
      },
      isTodaySelected (): boolean {
        return this.selectedDay.getTime() === this.today.getTime()
      },
      /** 表示期間の開始（0時） */
      rangeStartDay (): Date {
        const d = this.selectedDay
        switch (this.mode) {
          case 'week': {
            return addDays(d, -6)
          }
          case 'month': {
            return new Date(d.getFullYear(), d.getMonth() - 1, d.getDate() + 1)
          }
          case 'year': {
            return new Date(d.getFullYear() - 1, d.getMonth(), d.getDate() + 1)
          }
          default: {
            return d
          }
        }
      },
      rangeStart (): number {
        return this.rangeStartDay.getTime()
      },
      rangeEnd (): number {
        return addDays(this.selectedDay, 1).getTime()
      },
      rangeEntries (): TimelineEntry[] {
        return entriesInRange(this.entries, this.rangeStart, this.rangeEnd)
      },
      rangeLabel (): string {
        if (this.mode === 'day') {
          const base = this.formatDate(this.selectedDay, true)
          const diff = Math.round((this.today.getTime() - this.selectedDay.getTime()) / 86_400_000)
          if (diff === 0) {
            return `今日 ${base}`
          }
          if (diff === 1) {
            return `昨日 ${base}`
          }
          return base
        }
        const head = this.isTodaySelected
          ? { week: '過去1週間', month: '過去1ヶ月', year: '過去1年' }[this.mode] + ' '
          : ''
        return `${head}${this.formatShortDate(this.rangeStartDay)}〜${this.formatShortDate(this.selectedDay)}`
      },
      /** 前の日（記録がある日だけ） */
      olderDay (): Date | null {
        return this.days.find(d => d.getTime() < this.selectedDay.getTime()) ?? null
      },
      /** 次の日（記録がある日だけ） */
      newerDay (): Date | null {
        const newer = this.days.filter(d => d.getTime() > this.selectedDay.getTime())
        return newer.at(-1) ?? null
      },
      canPrev (): boolean {
        if (this.mode === 'day') {
          return !!this.olderDay
        }
        const oldest = this.days.at(-1)
        return !!oldest && oldest.getTime() < this.rangeStart
      },
      canNext (): boolean {
        if (this.mode === 'day') {
          return !!this.newerDay
        }
        return this.selectedDay.getTime() < this.today.getTime()
      },
      /** 1日表示の一覧（新しい順） */
      dayItems (): DayItem[] {
        if (this.mode !== 'day') {
          return []
        }
        const last = this.entries.at(-1)
        let no = 0
        const items: DayItem[] = this.rangeEntries.map(entry => {
          if (entry.type === 'stay') {
            no++
          }
          return {
            key: `${entry.type}-${entry.start}`,
            entry,
            no: entry.type === 'stay' ? no : 0,
            distance: entry.type === 'move' ? pathLengthM(entry.path) : 0,
            ongoing: entry === last && this.now - entry.end < 5 * 60_000,
          }
        })
        // eslint-disable-next-line unicorn/no-array-reverse
        return items.reverse()
      },
      dayStays (): DayItem[] {
        return this.dayItems.filter(i => i.entry.type === 'stay')
      },
      stayCount (): number {
        return this.rangeEntries.filter(e => e.type === 'stay').length
      },
      moveDistance (): number {
        return this.rangeEntries.reduce((sum, e) => sum + (e.type === 'move' ? pathLengthM(e.path) : 0), 0)
      },
      /** 地図に描く移動経路（期間表示では間引く） */
      mapMoves (): { key: string, latLngs: [number, number][] }[] {
        const moves = this.rangeEntries.filter((e): e is TimelineMove => e.type === 'move')
        const maxPerMove = this.mode === 'day'
          ? Number.POSITIVE_INFINITY
          : Math.max(10, Math.floor(MAX_RANGE_PATH_POINTS / Math.max(1, moves.length)))
        return moves.map(m => ({
          key: `move-${m.start}`,
          latLngs: simplifyPath(m.path, maxPerMove).map(p => [p[0], p[1]] as [number, number]),
        }))
      },
      /** 期間表示用：近い場所（約200m四方）の滞在をまとめたもの */
      staySpots (): { key: string, lat: number, lng: number, count: number, duration: number, radius: number }[] {
        const spots = new Map<string, { lat: number, lng: number, count: number, duration: number }>()
        for (const e of this.rangeEntries) {
          if (e.type !== 'stay') {
            continue
          }
          const key = `${Math.round(e.lat * 500)},${Math.round(e.lng * 500)}`
          const spot = spots.get(key)
          if (spot) {
            spot.lat = (spot.lat * spot.count + e.lat) / (spot.count + 1)
            spot.lng = (spot.lng * spot.count + e.lng) / (spot.count + 1)
            spot.count++
            spot.duration += e.end - e.start
          } else {
            spots.set(key, { lat: e.lat, lng: e.lng, count: 1, duration: e.end - e.start })
          }
        }
        return [...spots.entries()].map(([key, s]) => ({
          key,
          ...s,
          radius: 6 + Math.min(10, Math.log2(s.count) * 2),
        }))
      },
      /** 期間表示用：日ごとのまとめ（新しい順） */
      daySummaries (): { day: Date, time: number, stays: number, distance: number, first: number, last: number }[] {
        if (this.mode === 'day') {
          return []
        }
        const map = new Map<number, { day: Date, time: number, stays: number, distance: number, first: number, last: number }>()
        for (const e of this.rangeEntries) {
          // 開始が期間より前のものは、期間の初日に含める
          const startDay = new Date(Math.max(e.start, this.rangeStart))
          startDay.setHours(0, 0, 0, 0)
          const time = startDay.getTime()
          let sum = map.get(time)
          if (!sum) {
            sum = { day: startDay, time, stays: 0, distance: 0, first: e.start, last: e.end }
            map.set(time, sum)
          }
          if (e.type === 'stay') {
            sum.stays++
          } else {
            sum.distance += pathLengthM(e.path)
          }
          sum.first = Math.min(sum.first, e.start)
          sum.last = Math.max(sum.last, e.end)
        }
        // eslint-disable-next-line unicorn/no-array-sort
        return [...map.values()].sort((a, b) => b.time - a.time)
      },
      initialCenter (): [number, number] {
        const last = this.rangeEntries.at(-1)
        return last ? [last.lat, last.lng] : [35.681, 139.767]
      },
    },
    watch: {
      rangeEntries () {
        this.selectedKey = null
        this.$nextTick(() => this.fitToRange())
      },
    },
    mounted () {
      // 今日の記録がなければ、記録がある最新の日を表示する
      if (!this.dayKeys.has(this.today.getTime()) && this.days.length > 0) {
        this.selectedDay = this.days[0]!
      }
    },
    methods: {
      onMapReady (map: any) {
        this.map = markRaw(map)
        // ダイアログの表示アニメーション後にサイズを再計算する
        setTimeout(() => {
          this.map?.invalidateSize()
          this.fitToRange()
        }, 350)
      },
      goPrev () {
        switch (this.mode) {
          case 'day': {
            if (this.olderDay) {
              this.selectedDay = this.olderDay
            }
            break
          }
          case 'week': {
            this.selectedDay = addDays(this.selectedDay, -7)
            break
          }
          case 'month': {
            this.selectedDay = addDays(this.rangeStartDay, -1)
            break
          }
          case 'year': {
            this.selectedDay = addDays(this.rangeStartDay, -1)
            break
          }
        }
      },
      goNext () {
        let next: Date
        switch (this.mode) {
          case 'day': {
            if (!this.newerDay) {
              return
            }
            next = this.newerDay
            break
          }
          case 'week': {
            next = addDays(this.selectedDay, 7)
            break
          }
          case 'month': {
            next = new Date(this.selectedDay.getFullYear(), this.selectedDay.getMonth() + 1, this.selectedDay.getDate())
            break
          }
          default: {
            next = new Date(this.selectedDay.getFullYear() + 1, this.selectedDay.getMonth(), this.selectedDay.getDate())
          }
        }
        this.selectedDay = next.getTime() > this.today.getTime() ? this.today : next
      },
      goToday () {
        this.today = startOfToday()
        this.selectedDay = this.today
      },
      openDay (day: Date) {
        this.mode = 'day'
        this.selectedDay = day
      },
      openCalendar () {
        this.calendarValue = this.selectedDay
        this.calendarDialog = true
      },
      pickCalendarDate () {
        if (this.calendarValue) {
          const d = new Date(this.calendarValue)
          d.setHours(0, 0, 0, 0)
          this.selectedDay = d
        }
        this.calendarDialog = false
      },
      /** カレンダーで選べる日：記録がある日と今日 */
      isAllowedDate (value: unknown): boolean {
        const d = new Date(value as string | number | Date)
        d.setHours(0, 0, 0, 0)
        return this.dayKeys.has(d.getTime()) || d.getTime() === this.today.getTime()
      },
      /** 表示期間のすべての地点が入るように地図を合わせる */
      fitToRange () {
        if (!this.map) {
          return
        }
        const points: [number, number][] = []
        for (const m of this.mapMoves) {
          points.push(...m.latLngs)
        }
        for (const e of this.rangeEntries) {
          if (e.type === 'stay') {
            points.push([e.lat, e.lng])
          }
        }
        this.fitPoints(points)
      },
      fitPoints (points: [number, number][]) {
        if (!this.map || points.length === 0) {
          return
        }
        if (points.length === 1) {
          this.map.setView(points[0], 16)
          return
        }
        this.map.fitBounds(points, { padding: [32, 32], maxZoom: 17 })
      },
      select (item: DayItem) {
        this.selectedKey = this.selectedKey === item.key ? null : item.key
        if (this.selectedKey === null) {
          this.fitToRange()
          return
        }
        if (item.entry.type === 'move') {
          this.fitPoints(item.entry.path.map(p => [p[0], p[1]] as [number, number]))
        } else {
          this.map?.setView([item.entry.lat, item.entry.lng], 17)
        }
        // 一覧の該当行が見えるようにする
        this.$nextTick(() => {
          const list = this.$refs.list as HTMLElement | undefined
          list?.querySelector('.item.selected')?.scrollIntoView({ block: 'nearest', behavior: 'smooth' })
        })
      },
      async lookupAddress (item: DayItem) {
        const stay = item.entry as TimelineStay
        this.loadingAddressKey = item.key
        const address = await this.getAddress(stay.lat, stay.lng)
        this.loadingAddressKey = null
        this.$emit('address', stay, address ?? '住所を取得できませんでした')
      },
      moveIcon (move: TimelineMove): string {
        const kmh = this.speedKmh(move)
        if (kmh < 7) {
          return 'mdi-walk'
        }
        if (kmh < 20) {
          return 'mdi-bike'
        }
        return 'mdi-car'
      },
      moveLabel (move: TimelineMove): string {
        const kmh = this.speedKmh(move)
        if (kmh < 7) {
          return '移動（徒歩）'
        }
        if (kmh < 20) {
          return '移動（自転車など）'
        }
        return '移動（車・電車など）'
      },
      speedKmh (move: TimelineMove): number {
        const hours = (move.end - move.start) / 3_600_000
        return hours > 0 ? pathLengthM(move.path) / 1000 / hours : 0
      },
      weekName (d: Date): string {
        return WEEK[d.getDay()]!
      },
      /** 12月8日（火）。年が違うときは年も付ける */
      formatDate (d: Date, withWeek: boolean): string {
        const base = `${d.getMonth() + 1}月${d.getDate()}日${withWeek ? `（${WEEK[d.getDay()]}）` : ''}`
        return d.getFullYear() === this.today.getFullYear() ? base : `${d.getFullYear()}年${base}`
      },
      /** 12/8。今年以外は 2025/12/8 */
      formatShortDate (d: Date): string {
        const md = `${d.getMonth() + 1}/${d.getDate()}`
        return d.getFullYear() === this.today.getFullYear() ? md : `${d.getFullYear()}/${md}`
      },
      formatClock (t: number): string {
        const d = new Date(t)
        return `${d.getHours()}:${String(d.getMinutes()).padStart(2, '0')}`
      },
      /** 1日表示用：別の日なら日付も付ける */
      formatTime (t: number): string {
        const d = new Date(t)
        const sameDay = d.getFullYear() === this.selectedDay.getFullYear()
          && d.getMonth() === this.selectedDay.getMonth()
          && d.getDate() === this.selectedDay.getDate()
        return sameDay ? this.formatClock(t) : `${d.getMonth() + 1}/${d.getDate()} ${this.formatClock(t)}`
      },
      formatDuration (ms: number): string {
        const min = Math.max(0, Math.round(ms / 60_000))
        if (min < 1) {
          return '1分未満'
        }
        if (min < 60) {
          return `${min}分`
        }
        const h = Math.floor(min / 60)
        const m = min % 60
        return m === 0 ? `${h}時間` : `${h}時間${m}分`
      },
      formatDistance (m: number): string {
        return m < 1000 ? `${Math.round(m)}m` : `${(m / 1000).toFixed(1)}km`
      },
    },
  }
</script>

<style lang="scss" scoped>
.timeline-view {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
}
.day-nav {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 4px;
  .day-label {
    text-align: center;
    padding: 4px 12px;
    border-radius: 8px;
    cursor: pointer;
    .date {
      font-weight: bold;
      font-size: 1.05em;
      display: flex;
      align-items: center;
      justify-content: center;
    }
    .summary {
      font-size: 0.8em;
      opacity: 0.7;
    }
  }
}
.period-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 4px 12px 8px;
}
.map-wrap {
  height: 38%;
  min-height: 200px;
  flex-shrink: 0;
  position: relative;
  .no-data {
    height: 100%;
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 8px;
    opacity: 0.6;
    background: rgba(var(--v-theme-on-surface), 0.05);
  }
}
.stay-badge {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  background: #1e88e5;
  color: white;
  border: 2px solid white;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.4);
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: bold;
  font-size: 13px;
  &.selected {
    background: #ff5722;
    transform: scale(1.2);
  }
}
.list {
  flex: 1;
  overflow-y: auto;
  padding: 8px 0 24px;
  .item {
    display: flex;
    align-items: stretch;
    padding: 0 12px;
    cursor: pointer;
    &.selected {
      background: rgba(var(--v-theme-primary), 0.12);
    }
    .time {
      width: 3.6em;
      flex-shrink: 0;
      text-align: right;
      padding: 12px 8px 0 0;
      font-size: 0.85em;
      opacity: 0.7;
    }
    .rail {
      width: 32px;
      flex-shrink: 0;
      display: flex;
      flex-direction: column;
      align-items: center;
      position: relative;
      &::before {
        content: '';
        position: absolute;
        top: 0;
        bottom: 0;
        width: 2px;
        background: rgba(var(--v-theme-on-surface), 0.2);
      }
      .dot,
      .icon {
        position: relative;
        margin-top: 10px;
        width: 26px;
        height: 26px;
        border-radius: 50%;
        display: flex;
        align-items: center;
        justify-content: center;
      }
      .dot {
        background: #1e88e5;
        color: white;
        font-weight: bold;
        font-size: 12px;
      }
      .icon {
        background: rgb(var(--v-theme-surface));
        border: 2px solid rgba(var(--v-theme-on-surface), 0.3);
      }
    }
    &.move .rail::before {
      background: repeating-linear-gradient(
        to bottom,
        #1e88e5 0 6px,
        transparent 6px 10px
      );
    }
    .body {
      flex: 1;
      padding: 10px 0 14px 10px;
      min-width: 0;
      .title {
        font-weight: bold;
        .now {
          margin-left: 8px;
          font-size: 0.75em;
          padding: 1px 6px;
          border-radius: 8px;
          background: #43a047;
          color: white;
          vertical-align: middle;
        }
      }
      .sub {
        font-size: 0.85em;
        opacity: 0.75;
      }
      .address {
        font-size: 0.85em;
        margin-top: 2px;
        &.loading {
          opacity: 0.6;
        }
      }
      .address-button {
        margin-top: 4px;
        letter-spacing: normal;
      }
    }
  }
  .day-row {
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 10px 12px;
    cursor: pointer;
    border-bottom: 1px solid rgba(var(--v-theme-on-surface), 0.08);
    .date-box {
      width: 3.4em;
      flex-shrink: 0;
      text-align: center;
      .md {
        font-weight: bold;
        font-size: 1.05em;
      }
      .week {
        font-size: 0.8em;
        opacity: 0.7;
      }
      &.sunday {
        color: #e53935;
      }
      &.saturday {
        color: #1e88e5;
      }
    }
    .body {
      flex: 1;
      min-width: 0;
      .title {
        font-weight: bold;
      }
      .sub {
        font-size: 0.85em;
        opacity: 0.7;
      }
    }
    .chevron {
      opacity: 0.5;
    }
  }
  .empty {
    padding: 24px;
    text-align: center;
    opacity: 0.6;
  }
}
</style>

<style lang="scss">
/* LIcon のデフォルト背景（白い四角）を消す */
.timeline-stay-icon {
  background: transparent !important;
  border: none !important;
}
</style>
