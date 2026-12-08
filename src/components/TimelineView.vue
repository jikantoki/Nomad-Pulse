<template lang="pug">
.timeline-view
  //-- 日付の切り替え --
  .day-nav
    v-btn(
      icon="mdi-chevron-left"
      variant="text"
      :disabled="!olderDay"
      @click="selectDay(olderDay)"
      )
    .day-label
      p.date {{ dayLabel }}
      p.summary(v-if="dayEntries.length")
        | 滞在 {{ dayStays.length }}か所
        template(v-if="dayMoves.length") ・移動 {{ formatDistance(dayMoveDistance) }}
    v-btn(
      icon="mdi-chevron-right"
      variant="text"
      :disabled="!newerDay"
      @click="selectDay(newerDay)"
      )
  //-- 地図 --
  .map-wrap
    LMap(
      v-if="dayEntries.length"
      :zoom="15"
      :center="initialCenter"
      :use-global-leaflet="false"
      :options="{ zoomControl: false, attributionControl: true }"
      style="height: 100%; width: 100%"
      @ready="onMapReady"
      )
      LTileLayer(
        url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
        attribution='&copy; <a href="https://www.openstreetmap.org/copyright" target="_blank">OpenStreetMap</a> contributors'
      )
      //- 移動経路
      LPolyline(
        v-for="item of dayMoves"
        :key="'move-' + item.entry.start"
        :lat-lngs="item.entry.path.map(p => [p[0], p[1]])"
        :color="selectedKey === item.key ? '#ff5722' : '#1e88e5'"
        :weight="selectedKey === item.key ? 6 : 4"
        :opacity="selectedKey === null || selectedKey === item.key ? 0.9 : 0.4"
        @click="select(item)"
        )
      //- 滞在地点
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
    .no-data(v-else)
      v-icon(size="48") mdi-map-marker-off-outline
      p この日の記録はありません
  //-- 一覧 --
  .list(ref="list")
    .item(
      v-for="item of dayItems"
      :key="item.key"
      :class="[item.entry.type, { selected: selectedKey === item.key }]"
      v-ripple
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
</template>

<script lang="ts">
  import type { PropType } from 'vue'
  import { LIcon, LMap, LMarker, LPolyline, LTileLayer } from '@vue-leaflet/vue-leaflet'
  import { markRaw } from 'vue'
  import {
    daysWithData,
    entriesOfDay,
    pathLengthM,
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

  const WEEK = ['日', '月', '火', '水', '木', '金', '土']

  export default {
    name: 'TimelineView',
    components: { LIcon, LMap, LMarker, LPolyline, LTileLayer },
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
      const today = new Date()
      today.setHours(0, 0, 0, 0)
      return {
        selectedDay: today,
        selectedKey: null as string | null,
        loadingAddressKey: null as string | null,
        map: null as any,
        now: Date.now(),
      }
    },
    computed: {
      days (): Date[] {
        return daysWithData(this.entries)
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
      dayLabel (): string {
        const d = this.selectedDay
        const today = new Date()
        today.setHours(0, 0, 0, 0)
        const diff = Math.round((today.getTime() - d.getTime()) / 86_400_000)
        const base = `${d.getMonth() + 1}月${d.getDate()}日（${WEEK[d.getDay()]}）`
        if (diff === 0) {
          return `今日 ${base}`
        }
        if (diff === 1) {
          return `昨日 ${base}`
        }
        return d.getFullYear() === today.getFullYear() ? base : `${d.getFullYear()}年${base}`
      },
      dayEntries (): TimelineEntry[] {
        return entriesOfDay(this.entries, this.selectedDay)
      },
      /** 新しい順の一覧 */
      dayItems (): DayItem[] {
        const last = this.entries.at(-1)
        let no = 0
        const items: DayItem[] = this.dayEntries.map(entry => {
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
      dayMoves (): (DayItem & { entry: TimelineMove })[] {
        return this.dayItems.filter(i => i.entry.type === 'move') as (DayItem & { entry: TimelineMove })[]
      },
      dayMoveDistance (): number {
        return this.dayMoves.reduce((sum, i) => sum + i.distance, 0)
      },
      initialCenter (): [number, number] {
        const first = this.dayItems[0]?.entry
        return first ? [first.lat, first.lng] : [35.681, 139.767]
      },
    },
    watch: {
      dayEntries () {
        this.$nextTick(() => this.fitToDay())
      },
    },
    mounted () {
      // 今日の記録がなければ、記録がある最新の日を表示する
      const today = this.selectedDay.getTime()
      if (!this.days.some(d => d.getTime() === today) && this.days.length > 0) {
        this.selectedDay = this.days[0]!
      }
    },
    methods: {
      onMapReady (map: any) {
        this.map = markRaw(map)
        // ダイアログの表示アニメーション後にサイズを再計算する
        setTimeout(() => {
          this.map?.invalidateSize()
          this.fitToDay()
        }, 350)
      },
      selectDay (day: Date | null) {
        if (!day) {
          return
        }
        this.selectedKey = null
        this.selectedDay = day
      },
      /** その日のすべての地点が入るように地図を合わせる */
      fitToDay () {
        if (!this.map) {
          return
        }
        const points: [number, number][] = []
        for (const e of this.dayEntries) {
          if (e.type === 'move') {
            for (const p of e.path) {
              points.push([p[0], p[1]])
            }
          } else {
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
          this.fitToDay()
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
      formatTime (t: number): string {
        const d = new Date(t)
        const hm = `${d.getHours()}:${String(d.getMinutes()).padStart(2, '0')}`
        const sameDay = d.getFullYear() === this.selectedDay.getFullYear()
          && d.getMonth() === this.selectedDay.getMonth()
          && d.getDate() === this.selectedDay.getDate()
        return sameDay ? hm : `${d.getMonth() + 1}/${d.getDate()} ${hm}`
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
    .date {
      font-weight: bold;
      font-size: 1.05em;
    }
    .summary {
      font-size: 0.8em;
      opacity: 0.7;
    }
  }
}
.map-wrap {
  height: 40%;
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
