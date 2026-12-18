import { defineStore } from 'pinia'

export const useSettingsStore = defineStore('settings', {
  state: () => ({
    /** 表示と言語設定 */
    display: {
      /** テーマ */
      theme: 'system' as 'system' | 'light' | 'dark',
      /** 言語 */
      language: '日本語' as const,
    },
    /** 通知設定 */
    notification: {},
    /** 位置情報とプライバシー */
    location: {
      /** 共有の一時停止 */
      pause: false,
      /** 共有する時間 */
      shareTime: {
        /** Trueなら、StartからEndまでの時間しか共有しない */
        enabled: false,
        /** 共有開始時間 */
        start: {
          hour: 0,
          min: 0,
        },
        /** 共有終了時間 */
        end: {
          hour: 0,
          min: 0,
        },
      },
      /** 共有する場所と距離 */
      shareLocation: {
        /** Trueなら、centerからdistanceの距離にいる時しか共有しない */
        enabled: false,
        centerLatlng: [0, 0],
        /** centerから何m先までシェアを有効にするか */
        distance: 0,
      },
    },
    /** タイムライン設定 */
    timeline: {},
    /** 開発者オプション */
    developerOptions: {
      /** 開発者オプションが有効 */
      enabled: false,
      /**
       * 位置情報の取得方法
       * smart: 適応間隔・変化駆動送信・他アプリの測位への相乗り（省電力、既定）
       * legacy: 従来どおり毎回新規取得して送信
       */
      locationMode: 'smart' as 'smart' | 'legacy',
    },
    /** 画面からは見えない設定 */
    hidden: {},
  }),
  persist: true,
})
