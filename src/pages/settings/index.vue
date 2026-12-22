<template lang="pug">
v-card(
  style="width: 100%; height: 100%; display: flex; flex-direction: column;"
  )
  v-card-actions
    p.ml-2(style="font-size: 1.3em") 設定
    v-spacer
    v-btn(
      text
      @click="$router.back()"
      icon="mdi-close"
      )
  v-card-text(style="flex: 1; min-height: 0; overflow-y: auto;")
    .settings-list
      .setting-item(
        v-ripple
        @click="$router.push('/settings/display')"
        )
        .icon
          v-icon mdi-palette-outline
        .text
          p.title 外観
          p.description テーマ、色、言語
      .setting-item(
        v-ripple
        @click="openNotificationSettings"
        )
        .icon
          v-icon mdi-bell-outline
        .text
          p.title 通知
          p.description メール、プッシュ通知
      .setting-item(
        v-ripple
        @click="$router.push('/settings/privacy')"
        )
        .icon
          v-icon mdi-lock-outline
        .text
          p.title 位置情報とプライバシー
          p.description 位置情報の共有条件の設定
      .setting-item(
        v-ripple
        @click="$router.push('/settings/timeline')"
        )
        .icon
          v-icon mdi-file-document-outline
        .text
          p.title タイムライン
          p.description 履歴データの管理
      .setting-item(
        v-ripple
        @click="openBatterySettings"
        )
        .icon
          v-icon mdi-battery
        .text
          p.title バッテリーのバックグラウンド設定
          p.description 位置情報を追跡するために、バッテリーの最適化を無効化してください
      .setting-item(
        v-ripple
        @click="$router.push('/terms')"
        )
        .icon
          v-icon mdi-file-document-outline
        .text
          p.title 利用規約
      .setting-item(
        v-ripple
        @click="openURL('https://enoki.xyz/privacy')"
        )
        .icon
          v-icon mdi-shield-lock-outline
        .text
          p.title プライバシーポリシー
          p.description 外部リンクが立ち上がります
      .setting-item(
        v-ripple
        @click="$router.push('/about')"
        )
        .icon
          v-icon mdi-information-outline
        .text
          p.title このアプリについて
          p.description バージョン情報
      .setting-item(
        v-if="settings.developerOptions.enabled"
        v-ripple
        @click="$router.push('/settings/developer-options')"
        )
        .icon(
          style="background-color: rgba(var(--v-theme-primary), 1); color: white;"
        )
          v-icon mdi-bug-outline
        .text
          p.title 開発者オプション
          p.description 特定のモバイル向けの機能を強制有効
      .setting-item(
        v-ripple
        @click="logoutRequest()"
        v-if="!myProfile.guest"
        )
        .icon(style="background: rgba(var(--v-theme-error), 1);")
          v-icon mdi-logout
        .text
          p.title ログアウト
          p.description またお会いしましょう！
      .my-16
v-dialog(
  v-model="logoutDialog"
  max-width="400"
  )
  v-card
    v-card-title(class="headline") ログアウトしますか？
    v-card-text
      | ログアウトすると、再度ログインするまでデータの同期が行われません。
    v-card-actions
      v-spacer
      v-btn(
        text
        @click="logoutDialog = false"
        append-icon="mdi-close"
        ) キャンセル
      v-btn(
        text
        style="background: rgba(var(--v-theme-error), 1); color: white;"
        append-icon="mdi-logout"
        @click="logout"
        ) ログアウト
</template>

<script lang="ts">
  import { Browser } from '@capacitor/browser'
  import { Toast } from '@capacitor/toast'
  import { AndroidSettings, IOSSettings, NativeSettings } from 'capacitor-native-settings'
  import { openBatteryOptimizationSettings } from '@/js/nativeService'
  import { useMyProfileStore } from '@/stores/myProfile'
  import mixins from '@/mixins/mixins'
  import { useSettingsStore } from '@/stores/settings'

  export default {
    name: 'SettingsPage',
    mixins: [mixins],
    data () {
      return {
        logoutDialog: false,
        myProfile: useMyProfileStore(),
        settings: useSettingsStore(),
      }
    },
    async mounted () {},
    methods: {
      logoutRequest () {
        this.logoutDialog = true
      },
      async logout () {
        this.logoutDialog = false
        // サーバー側のアクセストークンも失効させる（失敗してもローカルは消す）
        try {
          if (this.myProfile.userId && this.myProfile.userToken) {
            await this.sendAjaxWithAuth('/logoutAccount.php', {
              id: this.myProfile.userId,
              ['token']: this.myProfile.userToken,
            })
          }
        } catch (error) {
          console.error('logout request failed', error)
        }
        this.myProfile.reset()
        this.$router.push('/login')
      },
      async openNotificationSettings () {
        await NativeSettings.open({
          optionAndroid: AndroidSettings.AppNotification,
          optionIOS: IOSSettings.AppNotification,
        })
      },
      async openBatterySettings () {
        /** Androidでは Nomad Pulse だけの「バッテリー最適化を停止」画面を開く */
        const ignoring = await openBatteryOptimizationSettings()
        if (ignoring === null) {
          await NativeSettings.open({
            optionAndroid: AndroidSettings.BatteryOptimization,
            optionIOS: IOSSettings.App,
          })
        } else if (ignoring) {
          Toast.show({ text: 'バッテリーは「制限なし」に設定されています' })
        } else {
          Toast.show({ text: 'バッテリーが「制限なし」になっていません' })
        }
      },
      /** URLをブラウザで開く */
      async openURL (url: string) {
        await Browser.open({ url: url })
      },
    },
  }
</script>

<style lang="scss" scoped>
  .settings-list {
    display: flex;
    flex-direction: column;
    gap: 1em;
    .setting-item {
      display: flex;
      flex-direction: row;
      align-items: center;
      gap: 1em;
      padding: 1em;
      border-radius: 8px;
      cursor: pointer;
      .icon {
        background: rgba(var(--v-theme-on-surface), 0.1);
        border-radius: 50%;
        width: 40px;
        min-width: 40px;
        height: 40px;
        display: flex;
        align-items: center;
        justify-content: center;
      }
      .text {
        .title {
          font-weight: bold;
          font-size: 1.1em;
        }
        .description {
          font-size: 0.9em;
          color: #666;
        }
      }
    }
  }

</style>
