<template lang="pug">
v-dialog(
  :model-value="modelValue"
  max-width="500"
  @update:model-value="$emit('update:modelValue', $event)"
  )
  v-card
    v-card-title タイムラインのエクスポート
    v-card-text
      p.mb-3 書き出す形式を選んでください。
      .format-list
        .format-item(
          v-for="f of formats"
          :key="f.value"
          v-ripple
          :class="{ selected: format === f.value }"
          @click="format = f.value"
          )
          v-icon(size="28") {{ f.icon }}
          .text
            p.title {{ f.title }}
            p.description {{ f.description }}
      p.error-text.mt-3(v-if="errorMessage") {{ errorMessage }}
    v-card-actions
      v-spacer
      v-btn(
        text
        @click="$emit('update:modelValue', false)"
        ) キャンセル
      v-btn(
        text
        :loading="exporting"
        prepend-icon="mdi-export-variant"
        style="background-color: rgb(var(--v-theme-primary)); color: white;"
        @click="runExport"
        ) エクスポート
</template>

<script lang="ts">
  import type { PropType } from 'vue'
  import type { TimelineEntry } from '@/js/timeline'
  import { Toast } from '@capacitor/toast'
  import { exportTimeline, loadTimelineFile, type TimelineExportFormat } from '@/js/timelineExport'

  export default {
    name: 'TimelineExportDialog',
    props: {
      modelValue: {
        type: Boolean,
        default: false,
      },
      /** 書き出すデータ（省略時は保存ファイルから読み込む） */
      entries: {
        type: Array as PropType<TimelineEntry[] | null>,
        default: null,
      },
    },
    emits: ['update:modelValue'],
    data () {
      return {
        format: 'gpx' as TimelineExportFormat,
        exporting: false,
        errorMessage: '',
        formats: [
          {
            value: 'gpx' as TimelineExportFormat,
            icon: 'mdi-map-marker-path',
            title: 'GPX（地図アプリ向け）',
            description: 'Googleマイマップや地図・GPSログアプリで、移動経路と滞在地点を表示できます',
          },
          {
            value: 'csv' as TimelineExportFormat,
            icon: 'mdi-file-table-outline',
            title: 'CSV（表計算ソフト向け）',
            description: 'Excelなどで、滞在・移動の一覧を開けます',
          },
          {
            value: 'json' as TimelineExportFormat,
            icon: 'mdi-code-json',
            title: 'JSON（バックアップ）',
            description: '経路の全地点を含む、このアプリのデータそのものです',
          },
        ],
      }
    },
    watch: {
      modelValue (open: boolean) {
        if (open) {
          this.errorMessage = ''
        }
      },
    },
    methods: {
      async runExport () {
        this.exporting = true
        this.errorMessage = ''
        try {
          const entries = this.entries ?? await loadTimelineFile()
          if (entries.length === 0) {
            this.errorMessage = 'エクスポートできるタイムラインデータがありません'
            return
          }
          await exportTimeline(entries, this.format)
          this.$emit('update:modelValue', false)
        } catch (error: any) {
          // 共有シートを閉じただけの場合はエラーにしない
          const message = String(error?.message ?? error)
          if (/cancel/i.test(message)) {
            return
          }
          console.error(error)
          this.errorMessage = 'エクスポートに失敗しました'
          Toast.show({ text: 'エクスポートに失敗しました' })
        } finally {
          this.exporting = false
        }
      },
    },
  }
</script>

<style lang="scss" scoped>
.format-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  .format-item {
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 12px;
    border-radius: 12px;
    border: 2px solid rgba(var(--v-theme-on-surface), 0.12);
    cursor: pointer;
    &.selected {
      border-color: rgb(var(--v-theme-primary));
      background: rgba(var(--v-theme-primary), 0.08);
    }
    .title {
      font-weight: bold;
    }
    .description {
      font-size: 0.85em;
      opacity: 0.7;
    }
  }
}
.error-text {
  color: rgb(var(--v-theme-error));
}
</style>
