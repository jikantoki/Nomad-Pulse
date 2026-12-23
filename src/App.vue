<template lang="pug">
v-app
  common-splash-vue(v-show="splashScreen")
  v-main(style="height: 100dvh;")
    router-view
</template>

<script lang="ts">
  import { Capacitor } from '@capacitor/core'
  import { StatusBar, Style } from '@capacitor/status-bar'
  import commonSplashVue from './components/common/commonSplash.vue'
  import { setSystemBarsStyle, watchNativeServiceConfig } from './js/nativeService'
  import mixins from './mixins/mixins'
  import { useMyProfileStore } from './stores/myProfile'
  import { useSettingsStore } from './stores/settings'

  export default {
    name: 'App',
    components: {
      commonSplashVue,
    },
    mixins: [mixins],
    data () {
      return {
        splashScreen: true,
        myProfile: useMyProfileStore(),
        settings: useSettingsStore(),
      }
    },
    async mounted () {
      /** ステータスバー・ナビゲーションバーの裏の色を、テーマ（画面の色）に合わせ続ける */
      this.$watch(
        () => [this.$vuetify.theme.current.colors.surface, this.$vuetify.theme.current.dark] as const,
        ([color, dark]) => setSystemBarsStyle(String(color), Boolean(dark)),
        { immediate: true },
      )

      if (Capacitor.getPlatform() !== 'web') {
        StatusBar.setOverlaysWebView({
          overlay: false,
        })
      }
      /** ログイン情報 */
      if (this.myProfile.$state.guest == false) {
        if (this.myProfile.lastGetLocationTime) {
          this.myProfile.lastGetLocationTime = new Date(this.myProfile.lastGetLocationTime)
        }

        setTimeout(async () => {
          const token = this.myProfile.userToken
          const profile = await this.getProfile(this.myProfile.userId ?? '')
          if (profile) {
            /** ストアは置き換えず、取得した項目だけを直接代入する（反応性とpersistを保つ） */
            this.myProfile.userId = profile.userId ?? this.myProfile.userId
            this.myProfile.createdAt = profile.createdAt
            this.myProfile.status = profile.status
            this.myProfile.icon = profile.icon
            this.myProfile.coverImg = profile.coverImg
            this.myProfile.name = profile.name
            this.myProfile.message = profile.message
            this.myProfile.userToken = token
            this.myProfile.guest = false
          }
        }, 100)
      } else {
        this.myProfile.reset()
      }

      /** タスクキル後・端末起動直後も位置情報を送れるよう、ログイン情報と共有設定をネイティブ側へ同期 */
      watchNativeServiceConfig()

      // テーマに関する設定
      const themeOptions = localStorage.getItem('themeOptions')
      if (themeOptions && Capacitor.getPlatform() !== 'web') {
        const options = JSON.parse(themeOptions)
        switch (options.theme) {
          case true: {
            this.$vuetify.theme.change('light')
            StatusBar.setStyle({ style: Style.Light })
            break
          }
          case false: {
            this.$vuetify.theme.change('dark')
            StatusBar.setStyle({ style: Style.Dark })

            break
          }
          case undefined: {
            const systemTheme = window.matchMedia('(prefers-color-scheme: dark)').matches
            if (systemTheme) {
              StatusBar.setStyle({ style: Style.Dark })
              this.$vuetify.theme.change('dark')
            } else {
              StatusBar.setStyle({ style: Style.Light })
              this.$vuetify.theme.change('light')
            }

            break
          }
        }
      }

      /**
       * mountedの最後に記述
       */
      window.setTimeout(() => {
        this.splashScreen = false
      }, 500)
    },
  }
</script>

<style lang="scss">
body {
  user-select: none;
}

hr {
  border-color: rgba(var(--v-theme-on-surface), 0.3);
  margin: 0.5em 1em;
}

main {
  height: 100dvh;
  overflow: hidden;
}

//テーマカラーの変更
//青紫がテーマカラー！
.v-theme--dark {
  --v-theme-primary: 145,56,213!important;
}
.v-theme--light {
  --v-theme-primary: 145,56,213!important;
}
:root {
  --v-theme-primary: 145,56,213!important;
}

:root {
  font-size: 16px;
  --color-allow: #cceeff;
  --color-error: #ffcccc;
  --color-error: #cc2222;
  --color-success: #338833;
  /** アプリの色 */
  --accent-color: rgb(var(--v-theme-primary));
  /** アプリの色に合わせた文字色 */
  --accent-text-color: #ffffff;
  /** デフォルトのボーダー角の大きさ */
  --border-radius: 16px;
}

button {
  text-transform: none !important;
}

/** URLや日報をコピー用 */
pre {
  background: #cccccc;
  color: #000000;
  user-select: all;
  overflow-x: auto;
}

img {
  object-fit: cover;
  object-position: center;
}

// 表示バグ対策
.v-dialog > .v-overlay__content, .v-dialog > .v-overlay__content > form{
  align-items: center;
}
</style>
