<template lang="pug">
div(style="height: 100%; width: 100%")
  LMap(
    :zoom="leaflet.zoom"
    :center="leaflet.center"
    style="height: calc(100% - 5em); width: 100%"
    :useGlobalLeaflet="false"
    @update:zoom="leaflet.zoom = $event"
    @update:center="leaflet.center = $event"
    :options="{ zoomControl: false }"
    ref="map"
    )
    LTileLayer(
      url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
      attribution='&copy; <a href="https://www.openstreetmap.org/copyright" target="_blank">OpenStreetMap</a> contributors'
    )
    //- 自分の現在地マーカー
    MarkerCluster
      LMarker(
        :lat-lng="myLocation"
        @click="detailCardTarget = myProfile"
        )
        LIcon(
          :icon-size="[0,0]"
          style="border: none;"
          :icon-anchor="[16, 16]"
          )
          div(style="display: flex; align-items: center; width: auto;")
            img(
              loading="lazy"
              :src="myProfile?.icon ?? '/account_default.jpg'"
              style="height: 32px; width: 32px; border-radius: 9999px; border: solid 1px #000;"
              onerror="this.src='/account_default.jpg'"
              )
            p.ml-2.name-space(:style="leaflet.zoom >= 15 ? 'opacity: 1;' : 'opacity: 0;'")
              span(v-if="myProfile") {{ myProfile.name ?? myProfile.userId }}
      LMarker(
        v-for="(friend, cnt) of friendList"
        :lat-lng="[friend.location.lat, friend.location.lng]"
        @click="detailCardTarget = friend.friendProfile"
        )
        LIcon(
          :icon-size="[0,0]"
          style="border: none;"
          :icon-anchor="[16, 16]"
          )
          div(
            style="display: flex; align-items: center; width: auto;"
            :class="(elapsedSeconds(friend.friendProfile.lastGetLocationTime)) > 60 * 60 ? 'opacity05' : ''"
            )
            img(
              loading="lazy"
              :src="friend.friendProfile.icon && friend.friendProfile.icon.length ? friend.friendProfile.icon : '/account_default.jpg'"
              style="height: 32px; width: 32px; border-radius: 9999px; border: solid 1px #000;"
              onerror="this.src='/account_default.jpg'"
              )
            p.ml-2.name-space(:style="leaflet.zoom >= 15 ? 'opacity: 1;' : 'opacity: 0;'")
              span {{ friend.friendProfile.name && friend.friendProfile.name.length && friend.friendProfile.name != 'null' ? friend.friendProfile.name : friend.friendProfile.userId }}
  //-- 下部のアクションバー --
  .action-bar
    .buttons
      .button(
        v-ripple
        @click="setCurrentPosition"
        )
        v-icon mdi-map-marker
        p マップ
      .button(
        v-ripple
        @click="timelineMode = true"
        style="opacity: 0.8;"
        )
        v-icon mdi-chart-timeline-variant
        p タイムライン
      .button(
        v-ripple
        @click="optionsDialog = true"
        style="opacity: 0.8;"
        )
        v-icon mdi-dots-vertical
        p その他
  //-- 右下の現在地ボタン --
  .right-bottom-buttons
    .current-button
      v-btn(
        size="x-large"
        icon
        @click="setCurrentPosition"
        style="background-color: rgb(var(--v-theme-primary)); color: white"
        )
        v-icon mdi-crosshairs-gps
  //-- 左上の友達リストボタン --
  .left-top-buttons
    .current-button
      v-btn(
        size="x-large"
        icon
        @click="$router.push('/friendlist')"
        style="background-color: rgb(var(--v-theme-primary)); color: white"
        )
        v-icon mdi-account-multiple
  //-- 右上のアカウントボタン --
  .right-top-buttons
    .account-button
      .button(
        v-ripple
        @click="optionsDialog = true"
        style="cursor: pointer; border-radius: 9999px; height: 4em; width: 4em;"
        )
        img(
          loading="lazy"
          :src="myProfile && myProfile.icon ? myProfile.icon : '/account_default.jpg'"
          style="height: 4em; width: 4em; border-radius: 9999px; border: solid 2px #000;"
          onerror="this.src='/account_default.jpg'"
          )
    .account-button.my-2
      v-btn(
        v-ripple
        @click="$router.push('/qrcode')"
        icon="mdi-qrcode-scan"
        color="rgb(var(--v-theme-primary)"
        size="x-large"
      )
  //- 地図で押したアカウントの詳細カード
  .detail-card-target
    v-card(
      v-if="detailCardTarget"
      style="position: fixed; bottom: 0; left: 0; z-index: 1000; width: 100%; border-radius: 16px 16px 0 0;"
    )
      v-card-actions
        p.ml-2(
          style="display: flex; align-items: center;"
        )
          img.mr-2(
            :src="detailCardTarget.icon && detailCardTarget.icon.length ? detailCardTarget.icon : '/account_default.jpg'"
            style="height: 1.5em; width: 1.5em; border-radius: 9999px;"
            onerror="this.src='/account_default.jpg'"
            )
          span {{ detailCardTarget.name ? detailCardTarget.name : detailCardTarget.userId }}
        v-spacer
        v-btn(
          text
          @click="detailCardTarget = null"
          icon="mdi-close"
          )
      v-card-text
        .info
          v-icon mdi-card-account-details-outline
          p @{{ detailCardTarget.userId }}
        .info
          v-icon(
            v-if="detailCardTarget && detailCardTarget.battery"
            ) {{ chooseBatteryIcon(detailCardTarget.battery.parsent, detailCardTarget.battery.chargingNow) }}
          v-icon(
            v-else
          ) mdi-battery
          p {{ detailCardTarget.battery && detailCardTarget.battery.parsent ? detailCardTarget.battery.parsent.toFixed(0) + '%' : '取得できませんでした' }}
        .info
          v-icon mdi-map-marker-account
          p {{ detailCardTargetAddress ?? '住所取得中...' }}
        .info
          v-icon mdi-map-marker-distance
          p {{ detailCardTargetDistance ?? '距離計算中...' }}
        .info
          v-icon mdi-clock-outline
          p {{ diffLastGetTime(detailCardTarget.lastGetLocationTime) }}
        .info.pa-4(
          style="background-color: rgba(255, 255, 0, 0.3); border-radius: 16px;"
          v-show="elapsedSeconds(detailCardTarget.lastGetLocationTime) > 60 * 60"
        )
          v-icon mdi-information-outline
          p この友達は圏外、電源オフ、または位置情報の共有を停止している可能性があります。
        v-btn.my-2(
          text
          v-if="!detailCardTarget.guest"
          @click="$router.push(`/user/${detailCardTarget.userId}`)"
          prepend-icon="mdi-account-circle"
          style="background-color: rgb(var(--v-theme-primary)); width: 100%;"
        ) プロフィールを表示
        v-btn.my-2(
          text
          v-else
          @click="$router.push(`/login`)"
          prepend-icon="mdi-login"
          style="background-color: rgb(var(--v-theme-primary)); width: 100%;"
        ) ログイン
        v-btn.my-2(
          text
          @click="openGoogleMaps(detailCardTarget.location)"
          prepend-icon="mdi-map-marker"
          style="background-color: rgb(var(--v-theme-primary)); width: 100%;"
        ) Google Mapsで開く
  //-- 友達検索ダイアログ --
  v-dialog(
    v-model="searchFriendDialog"
  )
    v-card
      v-card-actions(
        style="width: 90vw;"
      )
        p.ml-2 友達を探す
        v-spacer
        v-btn(
          text
          @click="searchFriendDialog = false"
          icon="mdi-close"
          )
      v-card-text
        v-text-field(
          label="友達のID"
          prepend-icon="mdi-account"
          v-model="searchFriendId"
          @keydown="searchFriendErrorMessage = ''"
          @keydown.enter="searchFriend(searchFriendId)"
        )
        p(
          style="height: 1em;"
        ) {{ searchFriendErrorMessage }}
      v-card-actions
        v-btn(
          @click="searchFriend(searchFriendId)"
          prepend-icon="mdi-magnify"
          style="background-color: rgb(var(--v-theme-primary));"
          :loading="searchFriendLoading"
        ) 検索
  //-- オプションダイアログ --
  v-dialog(
    v-model="optionsDialog"
    transition="dialog-bottom-transition"
    fullscreen
  )
    v-card(
      style="width: 100%; height: 100%;"
    )
      v-card-actions
        p.ml-2(class="headline" style="font-size: 1.3em") ようこそ
        v-spacer
        v-btn(
          text
          @click="optionsDialog = false"
          icon="mdi-close"
          )
      v-card-text
        .account-details(
          style="display: flex; flex-direction: column; align-items: center; gap: 1em; margin-bottom: 1em;"
        )
          .account-img
            img(
              :src="myProfile && myProfile.icon ? myProfile.icon : '/account_default.jpg'"
              style="height: 8em; width: 8em; border-radius: 9999px;"
              onerror="this.src='/account_default.jpg'"
              )
          .account-info(
            style="text-align: center;"
          )
            p(
              v-if="myProfile.userId && !myProfile.guest"
              style="font-size: 1.2em; margin: 0; padding: 0;"
              ) {{ myProfile.name ? myProfile.name : myProfile.userId }}
            p(
              v-else
              style="font-size: 1.2em; margin: 0; padding: 0;"
              ) ログインしていません
            p(style="margin: 0; padding: 0;")
              | {{ myProfile.userId && !myProfile.guest ? `@${myProfile.userId}` : 'データは同期されていません' }}
            v-btn.my-2(
              v-if="myProfile.userId && !myProfile.guest"
              text
              @click="$router.push(`/user/${myProfile.userId}`)"
              append-icon="mdi-account-outline"
              style="background-color: rgb(var(--v-theme-primary));"
            ) プロフィールを表示
            v-btn.my-2(
              v-else
              text
              @click="$router.push('/login')"
              append-icon="mdi-login"
              style="background-color: rgb(var(--v-theme-primary)); color: white;"
            ) ログイン
        v-list.options-list
          v-list-item.item( @click="timelineMode = true" )
            .icon-and-text
              v-icon mdi-chart-timeline-variant
              v-list-item-title タイムライン
          v-list-item.item( @click="searchFriendDialog = true" )
            .icon-and-text
              v-icon mdi-magnify
              v-list-item-title 友達を探す
          v-list-item.item( @click="$router.push('qrcode')" )
            .icon-and-text
              v-icon mdi-qrcode-scan
              v-list-item-title QRコードで友達を探す
          v-list-item.item(
            @click="$router.push('/friendlist')"
            v-show="myProfile && myProfile.userId"
          )
            .icon-and-text
              v-icon mdi-account-multiple
              v-list-item-title 友達リスト
          v-list-item.item( @click="$router.push('/settings')" )
            .icon-and-text
              v-icon mdi-cog
              v-list-item-title 設定
          v-list-item.item( @click="$router.push('/terms')" )
            .icon-and-text
              v-icon mdi-file-document-outline
              v-list-item-title 利用規約
          v-list-item.item( @click="openURL('https://enoki.xyz/privacy')" )
            .icon-and-text
              v-icon mdi-shield-lock-outline
              v-list-item-title プライバシーポリシー
          v-list-item.item( @click="$router.push('/about')" )
            .icon-and-text
              v-icon mdi-information
              v-list-item-title このアプリについて
          v-list-item.item( @click="share('https://play.google.com/store/apps/details?id=xyz.enoki.nomadpulse', 'Nomad Pulse')" )
            .icon-and-text
              v-icon mdi-share-variant
              v-list-item-title このアプリを共有する
  //-- 位置情報利用許可ダイアログ --
  v-dialog(
    v-model="requestGeoPermissionDialog"
    persistent
    max-width="400"
  )
    v-card
      v-card-title(class="headline") 位置情報利用のお願い
      v-card-text
        .text-content
          p このアプリは現在地の表示、及びお互いに承認した友達と共有するために位置情報を利用します。
          .my-2
          p アプリを閉じている間や使用していない間も、正確な移動履歴を記録するためにバックグラウンドで位置情報を取得します。
          .my-2
          p また、バックグラウンドでもアプリを動かすために、通知の許可も必要です。
          .my-2
          p 続行するには、以下の「ええで！」を押してください。
        .privacy-policy-link.mt-4
          p
            span 詳細は
            a.pa-2.ma-2(
              @click="openURL('https://enoki.xyz/privacy')"
              style="background-color: rgb(var(--v-theme-primary)); color: white; cursor: pointer; border-radius: 8px;"
            ) プライバシーポリシー
            span をご覧ください。
      v-card-actions
        v-spacer
        v-btn(
          text
          @click="requestGeoPermissionDialog = false; requestBackgroundDialog = true"
          prepend-icon="mdi-close"
          ) 嫌だ！
        v-btn(
          style="background-color: rgb(var(--v-theme-primary)); color: white"
          text
          @click="requestGeoPermission"
          prepend-icon="mdi-check"
          ) ええで！
  //-- バックグラウンド許可ダイアログ
  v-dialog(
    v-model="requestBackgroundDialog"
    persistent
    max-width="600"
  )
    v-card
      v-card-title(class="headline") バックグラウンドでの通知の許可
      v-card-text
        p このアプリはバックグラウンドでも動き続けます。以下の操作で、バッテリーを「制限なし」に設定してください。
        ol.ma-6
          li 「ええで！」を押す
          li 「バッテリーの最適化を停止しますか？」と表示されたら「許可」を押す
        p.text-caption 確認が出ずにNomad Pulseのアプリ情報が開いた場合は、「バッテリー」から「制限なし」を選んで、「戻る」操作でこのアプリまで戻ってきてください。
        br
        p ちなみに、タスクキルをすると位置情報が更新できなくなるため、タスクキルはしないようにお願いします。
      v-card-actions
        v-spacer
        v-btn(
          text
          @click="requestBackgroundDialog = false"
          prepend-icon="mdi-close"
          ) 嫌だ！
        v-btn(
          style="background-color: rgb(var(--v-theme-primary)); color: white"
          text
          @click="requestBackground"
          prepend-icon="mdi-check"
          ) ええで！
  //-- タイムラインモード --
  v-dialog(
    v-model="timelineMode"
    fullscreen
    transition="dialog-bottom-transition"
  )
    v-card(
      style="width: 100%; height: 100%; display: flex; flex-direction: column;"
    )
      v-card-actions(style="flex-shrink: 0;")
        p.ml-2(class="headline" style="font-size: 1.3em") タイムライン
        v-spacer
        v-btn(
          text
          @click="timelineExportDialog = true"
          icon="mdi-export-variant"
          )
        v-btn(
          text
          @click="timelineMode = false"
          icon="mdi-close"
          )
      .timeline-dialog-body
        TimelineView(
          v-if="timelineMode"
          :entries="timelineData"
          :get-address="getAddress"
          @address="onTimelineAddress"
          )
  TimelineExportDialog(
    v-model="timelineExportDialog"
    :entries="timelineData"
    )
  v-dialog(
    v-model="acceptDialog"
    persistent
  )
    v-card
      v-card-title 友達リクエストが来ています！
      v-card-text
        p {{ acceptList.length }}人の友達があなたを待っています。承認してつながろう！
      v-card-actions
        v-btn(
          @click="acceptDialog = false"
        ) やめとく
        v-btn(
          @click="$router.push('/friendlist')"
          style="background-color: rgb(var(--v-theme-primary)); color: white"
        ) リクエストを見る
</template>

<script lang="ts">
  import type { BackgroundGeolocationPlugin } from '@capacitor-community/background-geolocation'
  import { App } from '@capacitor/app'
  import { BackgroundRunner } from '@capacitor/background-runner'
  import { Browser } from '@capacitor/browser'
  import { Capacitor, CapacitorHttp, registerPlugin } from '@capacitor/core'
  import { Device } from '@capacitor/device'
  import { Directory, Encoding, Filesystem } from '@capacitor/filesystem'
  import { Geolocation, type Position } from '@capacitor/geolocation'
  import { Share } from '@capacitor/share'
  import { Toast } from '@capacitor/toast'
  import { LIcon, LMap, LMarker, LTileLayer } from '@vue-leaflet/vue-leaflet'
  import { AndroidSettings, IOSSettings, NativeSettings } from 'capacitor-native-settings'
  import MarkerCluster from '@/components/MarkerCluster.vue'
  import TimelineExportDialog from '@/components/TimelineExportDialog.vue'
  import TimelineView from '@/components/TimelineView.vue'

  import muniArray from '@/js/muni'
  import { clearNativeTimelinePoints, fetchNativeTimelinePoints, markLocationSentByWeb, openBatteryOptimizationSettings, watchNativeLocation } from '@/js/nativeService'
  import { addTimelinePoint, normalizeTimeline, type TimelineEntry } from '@/js/timeline'
  // @ts-ignore
  import mixins from '@/mixins/mixins'
  import { useMyProfileStore } from '@/stores/myProfile'
  import { useSettingsStore } from '@/stores/settings'
  import 'leaflet/dist/leaflet.css'
  const BackgroundGeolocation = registerPlugin<BackgroundGeolocationPlugin>('BackgroundGeolocation')

  export default {
    components: {
      LMap,
      LMarker,
      LTileLayer,
      LIcon,
      MarkerCluster,
      TimelineView,
      TimelineExportDialog,
    },
    mixins: [mixins],
    data () {
      return {
        /** Leafletの設定 */
        leaflet: {
          zoom: 13,
          center: [35.690_430_765_555_42, 139.700_211_526_229_54],
        },
        /** 位置情報利用許可ダイアログの表示フラグ */
        requestGeoPermissionDialog: false,
        /** 自分の現在地 */
        myLocation: [0, 0],
        /** 最後に取得した位置情報 */
        lastGetLocation: [0, 0],
        /** 自分のバッテリー残量 */
        myBatteryPersent: 0 as number | undefined,
        /** 充電中かどうか */
        chargeingNow: false as boolean | undefined,
        /** 詳細カードのターゲット */
        detailCardTarget: null as {} | null,
        /** 詳細カードに現在の住所を表示 */
        detailCardTargetAddress: null as string | null,
        /** 詳細カードに現在地からの距離を表示 */
        detailCardTargetDistance: null as string | null,
        /** オプションダイアログの表示フラグ */
        optionsDialog: false,
        /** タイムラインモードかどうか */
        timelineMode: false,
        /** 自分のプロフィール */
        myProfile: useMyProfileStore(),
        /** 自分の位置情報を最後にいつ取得したか？ */
        lastGetMyLocationTime: null as Date | null,
        /** 最後にサーバーに位置情報を送信した時間 */
        lastUpdateMyLocationTime: new Date(0),
        /** バックグラウンド許可が欲しいダイアログフラグ */
        requestBackgroundDialog: false,
        /** 友達検索ダイアログ */
        searchFriendDialog: false,
        /** 検索する友達のID */
        searchFriendId: '',
        /** 友達検索中のローディング画面 */
        searchFriendLoading: false,
        /** 友達検索画面のエラー表示 */
        searchFriendErrorMessage: '',
        /** 環境変数 */
        env: null as any,
        /** 承認待ち友達リスト */
        acceptList: [] as any,
        /** 承認してほしい友達がいるダイアログ */
        acceptDialog: false,
        /** setIntervalしたものをクリアする用 */
        updateLocationInterval: null as any,
        /** 「◯分前」の表示を更新するための現在時刻（15秒ごとに更新） */
        clockNow: Date.now(),
        clockInterval: null as any,
        /** 詳細カードの住所を取得した地点（同じ地点なら住所を取り直さない） */
        detailCardTargetAddressKey: null as string | null,
        /** Androidのネイティブ位置情報の受信を止める関数 */
        stopNativeLocation: null as null | (() => void),
        /** 友達リスト */
        friendList: [] as any[],
        /** 設定ストア */
        settings: useSettingsStore(),
        /** タイムラインデータ（古い順、滞在と移動） */
        timelineData: [] as TimelineEntry[],
        /** タイムラインを最後にファイルへ保存した時刻 */
        timelineSavedAt: 0,
        /** ネイティブ側に溜まった位置を取り込み中かどうか */
        timelineImporting: false,
        /** ネイティブ側に溜まった位置を最後に取り込んだ時刻 */
        timelineImportedAt: 0,
        /** タイムラインのエクスポートダイアログ */
        timelineExportDialog: false,
      }
    },
    watch: {
      /** プロフィール詳細を押された時に、現在の住所を表示する */
      detailCardTarget: {
        handler: async function (newProfile) {
          if (!newProfile || !newProfile.location) {
            this.detailCardTargetAddress = null
            this.detailCardTargetDistance = null
            this.detailCardTargetAddressKey = null
            return
          } else {
            const latlng = newProfile.location
            // 住所は外部APIなので、同じ人・ほぼ同じ地点（約10m）なら取り直さない
            const addressKey = `${newProfile.userId}:${Number(latlng[0]).toFixed(4)},${Number(latlng[1]).toFixed(4)}`
            if (addressKey !== this.detailCardTargetAddressKey) {
              this.detailCardTargetAddressKey = addressKey
              const address = await this.getAddress(latlng[0], latlng[1])
              // 取得中に別の人・別の地点に切り替わっていたら反映しない
              if (this.detailCardTargetAddressKey === addressKey) {
                this.detailCardTargetAddress = address
              }
            }
            if (this.myLocation[0] && this.myLocation[1]) {
              const meters = this.calcDistance(
                [this.myLocation[0], this.myLocation[1]],
                [latlng[0], latlng[1]],
              )
              this.detailCardTargetDistance = meters < 1000
                ? `約 ${Math.round(meters)} m`
                : `約 ${(meters / 1000).toFixed(1)} km`
            } else {
              this.detailCardTargetDistance = null
            }
            return
          }
        },
        deep: true,
        immediate: true,
      },
      /** タイムラインを開くときは、ネイティブ側に溜まった分を取り込んでから表示する */
      timelineMode: {
        handler: async function (open: boolean) {
          if (open) {
            this.timelineImportedAt = 0
            await this.importNativeTimelinePoints()
          }
        },
      },
      /** ようこそ画面の表示状態を保存 */
      optionsDialog: {
        handler: async function (dialog: boolean) {
          localStorage.setItem('welcomeDialog', String(dialog))
        },
      },
    },
    async mounted () {
      // @ts-ignore
      this.env = import.meta.env as any

      /** ようこその復活 */
      const welcomeDialog = localStorage.getItem('welcomeDialog')
      if (welcomeDialog && welcomeDialog.toLowerCase() == 'true') {
        this.optionsDialog = true
      }

      /** ローカルストレージから最後に取得した位置情報を読み込み */
      const localStorageLatlng = localStorage.getItem('latlng')
      if (localStorageLatlng) {
        this.myLocation = JSON.parse(localStorageLatlng)
        this.lastGetLocation = JSON.parse(localStorageLatlng)
        /** バグるので0.1秒待ってから地図の中心を設定 */
        setTimeout(() => {
          this.leaflet.center = this.myLocation
          this.leaflet.zoom = 15
        }, 100)
      }

      /** ログイン情報 */
      if (this.myProfile.$state.guest == false) {
        if (this.myProfile.lastGetLocationTime) {
          this.myProfile.lastGetLocationTime = new Date(this.myProfile.lastGetLocationTime)
        }

        setTimeout(async () => {
          const token = this.myProfile.userToken
          const profile: any = await this.getProfile(this.myProfile.userId ?? '')
          if (profile) {
            profile.userToken = token
            profile.battery = this.myProfile.battery
            profile.guest = false
            this.myProfile = {
              ...this.myProfile,
              ...profile,
            }
          }
        }, 100)
      } else {
        this.myProfile.reset()
      }

      const locationList = localStorage.getItem('locationList')
      if (locationList) {
        this.friendList = JSON.parse(locationList)
        let cnt = 0
        for (const friend of this.friendList) {
          this.friendList[cnt].friendProfile.lastGetLocationTime = new Date(friend.location.unixtime * 1000)
          cnt++
        }
      }

      /** 位置情報の許可を確認 */
      if (Capacitor.getPlatform() === 'web') {
        /** 位置情報の許可を確認 */
        Geolocation.checkPermissions().then(result => {
          if (result.location === 'granted') {
            this.setCurrentPosition()
          } else {
            Geolocation.requestPermissions().then(result => {
              if (result.location === 'granted') {
                this.setCurrentPosition()
              }
            }).catch(() => {
              if (Capacitor.getPlatform() === 'web') {
                this.requestGeoPermissionDialog = true
              }
            })
          }
        })
      } else {
        /** スマホの場合、この方法で位置情報と通知を許可してもらう */
        const perm = await Geolocation.checkPermissions()
        if (perm.coarseLocation != 'granted' && perm.location != 'granted') {
          const permission = await BackgroundRunner.checkPermissions()
          if (permission.geolocation !== 'granted') {
            this.requestGeoPermissionDialog = true
          }
        }
      }

      /** バックボタンのリスナーを追加 */
      App.addListener('backButton', () => {
        if (this.timelineMode) {
          /** タイムラインモードを閉じる */
          this.timelineMode = false
        } else if (this.searchFriendDialog) {
          // 友達検索ダイアログを閉じる
          this.searchFriendDialog = false
        } else if (this.acceptDialog) {
          // 友達承認しろダイアログを閉じる
          this.acceptDialog = false
        } else if (this.optionsDialog) {
          /** オプションダイアログを閉じる */
          this.optionsDialog = false
        } else if (this.requestGeoPermissionDialog) {
          /** 位置情報利用許可ダイアログを閉じる */
          this.requestGeoPermissionDialog = false
        } else if (this.detailCardTarget) {
          /** 詳細カードを閉じる */
          this.detailCardTarget = null
        } else if (this.requestBackgroundDialog) {
          // ここはあえて何もしない
        } else if (this.requestGeoPermissionDialog) {
          // ここはあえて何もしない
        } else if (this.$route.path === '/') {
          /** ルートページならアプリを最小化 */
          App.minimizeApp()
          Toast.show({ text: 'アプリはバックグラウンドで実行されます' })
        } else {
          /** ルート以外のページなら1つ戻る */
          this.$router.back()
        }
      })

      /** ローカルに保存したタイムラインデータを読み込む */
      await this.loadTimeline()
      /**
       * アプリが止まっている間にネイティブ側へ溜まった位置を取り込む
       * 現在地の記録（下の5秒タイマー）が先に進んでしまうと、溜まった分の
       * 時刻が記録済み範囲に入って取り込めなくなるので、タイマー開始前に行う
       */
      await this.importNativeTimelinePoints()

      // Webの場合は従来のAPIで位置情報追跡
      if (Capacitor.getPlatform() === 'web') {
        /** 現在地を監視 */
        Geolocation.watchPosition({
          enableHighAccuracy: true,
          timeout: 20_000,
          interval: 20_000,
        }, position =>
          this.watchPosition(position),
        )
      }

      if (Capacitor.getPlatform() === 'android') {
        /**
         * Androidでは、アプリ独自の位置情報サービス（LocationForegroundService）から位置を受け取る
         * （BackgroundGeolocation も使うと常駐通知が2つになるため使わない）
         */
        this.stopNativeLocation = await watchNativeLocation(location => {
          this.lastGetLocation = [location.latitude, location.longitude]
        })
      } else if (Capacitor.getPlatform() !== 'web') {
        // iOSなどでは位置情報のバックグラウンド追跡にプラグインを使う
        BackgroundGeolocation.addWatcher({
          backgroundMessage: 'バックグラウンドで位置情報を取得しています。タスクキルしないでください。',
          backgroundTitle: '位置情報取得中',
          distanceFilter: 5,
          requestPermissions: false,
        }, (location, error) => {
          // あいまいな位置情報でも誤検知するので一旦消している
          // if (error) {
          //   if (error.code === 'NOT_AUTHORIZED') {
          //     this.requestBackgroundDialog = true
          //   }
          //   return console.error(error)
          // }

          const position = {
            coords: {
              latitude: location?.latitude,
              longitude: location?.longitude,
            },
          }
          if (position.coords.latitude
            && position.coords.longitude) {
            this.lastGetLocation = [
              position.coords.latitude,
              position.coords.longitude,
            ]
          }
          // this.watchPosition(position)
          return location
        }).then(watcherId => {
          localStorage.setItem('watcherId', watcherId)
        })
      }

      // 5秒に一回、位置情報に関わらずサーバーにリクエストを送る
      setInterval(async () => {
        /**
         * バックグラウンドから戻った直後は、現在地を記録する前に
         * ネイティブ側に溜まった分を取り込む（時刻の順序を守るため）
         */
        await this.importNativeTimelinePoints()
        if (this.lastGetLocation[0] && this.lastGetLocation[1]) {
          this.watchPosition({
            coords: {
              latitude: this.lastGetLocation[0],
              longitude: this.lastGetLocation[1],
            },
          })
        }
      }, 1000 * 5)

      // Getパラメータから友達IDがあればその人の位置情報場所に飛ぶ
      const urlParams = new URLSearchParams(window.location.search)
      const friendId = urlParams.get('viewUser')
      if (friendId) {
        const friend = this.friendList.find(f => f.friendProfile.userId === friendId)
        if (friend) {
          this.leaflet.center = [
            friend.location.lat,
            friend.location.lng,
          ]
        }
        this.optionsDialog = false
      } else {
        /** 現在地を取得し、地図の中心も移動 */
        await this.setCurrentPosition()
      }

      /** 遅延も考慮して0.5秒後に再度中心移動 */
      setTimeout(() => {
        // Getパラメータから友達IDがあればその人の位置情報場所に飛ぶ
        const urlParams = new URLSearchParams(window.location.search)
        const friendId = urlParams.get('viewUser')
        if (friendId) {
          const friend = this.friendList.find(f => f.friendProfile.userId === friendId)
          if (friend) {
            this.leaflet.center = [
              friend.location.lat,
              friend.location.lng,
            ]
          }
          urlParams.delete('viewUser')
          history.replaceState(null, '', window.location.pathname + '?' + urlParams.toString())
          history.pushState(null, '', window.location.pathname + '?' + urlParams.toString())
        } else {
          /** 現在地を取得し、地図の中心も移動 */
          this.setCurrentPosition()
        }
      }, 500)

      // 承認していない友達リクエストがあったらポップアップを表示
      const res: any = await this.sendAjaxWithAuth('/getMyFriendList.php', {
        id: this.myProfile.userId,
        token: this.myProfile.userToken,
        withLocation: true,
      })
      if (res && res.body) {
        const allFriendList: any[] = res.body.friendList
        this.acceptList = []
        if (allFriendList && allFriendList[0]) {
          for (const friend of allFriendList) {
            friend.friendProfile.userId = friend.friendRealId
            if (friend.status == 'request' && friend.fromUserId != res.body.mySecretId) {
              this.acceptList.push(friend.friendProfile)
            }
          }
        }
      }
      if (this.acceptList.length > 0 && history.length <= 2) {
        this.acceptDialog = true
      }

      /** 友達の現在地を更新 */
      this.updateLocation()
      /** 10秒に1回、サーバーと通信して位置情報を更新 */
      this.updateLocationInterval = setInterval(
        async () => this.updateLocation(),
        10_000)
      /** 「◯分前」の表示を時間の経過に合わせて更新する */
      this.clockInterval = setInterval(() => {
        this.clockNow = Date.now()
      }, 15_000)
    },
    unmounted () {
      App.removeAllListeners()
      this.stopNativeLocation?.()
      clearInterval(this.updateLocationInterval)
      clearInterval(this.clockInterval)
      /** 未保存のタイムラインを書き出す */
      this.saveTimeline()
    },
    methods: {
      /** タイムラインをファイルから読み込む（旧形式は変換し、増えすぎた行を整理する） */
      async loadTimeline () {
        let raw: unknown = []
        try {
          const file = await Filesystem.readFile({
            path: 'timeline.json',
            directory: Directory.Data,
            encoding: Encoding.UTF8,
          })
          raw = JSON.parse(String(file.data))
        } catch {
          raw = []
        }
        const before = Array.isArray(raw) ? raw.length : 0
        this.timelineData = normalizeTimeline(raw)
        if (before !== this.timelineData.length || before === 0) {
          await this.saveTimeline()
        }
      },
      /** タイムラインをファイルに保存する */
      async saveTimeline () {
        this.timelineSavedAt = Date.now()
        try {
          await Filesystem.writeFile({
            path: 'timeline.json',
            directory: Directory.Data,
            encoding: Encoding.UTF8,
            data: JSON.stringify(this.timelineData),
          })
        } catch (error) {
          console.error('タイムラインの保存に失敗しました', error)
        }
      },
      /** タイムライン画面で調べた住所を保存する */
      async onTimelineAddress (entry: TimelineEntry, address: string) {
        if (entry.type === 'stay') {
          entry.address = address
          await this.saveTimeline()
        }
      },
      /** 位置をタイムラインに記録する（滞在・移動の判定は src/js/timeline.ts） */
      async recordTimelinePoint (lat: number, lng: number, time = Date.now()) {
        const changed = addTimelinePoint(this.timelineData, lat, lng, time)
        // 行が増減したときはすぐ、それ以外は30秒に1回だけ保存する
        if (changed || Date.now() - this.timelineSavedAt > 30_000) {
          await this.saveTimeline()
        }
      },
      /**
       * アプリが止まっている間にネイティブ側へ溜まった位置を、
       * 元の時刻のままタイムラインに取り込む（Android専用、それ以外は何もしない）
       */
      async importNativeTimelinePoints () {
        if (this.timelineImporting || Date.now() - this.timelineImportedAt < 15_000) {
          return
        }
        this.timelineImporting = true
        try {
          const points = await fetchNativeTimelinePoints()
          this.timelineImportedAt = Date.now()
          if (points.length === 0) {
            return
          }
          points.sort((a, b) => a.time - b.time)
          for (const point of points) {
            if (Number.isFinite(point.latitude) && Number.isFinite(point.longitude) && Number.isFinite(point.time)) {
              addTimelinePoint(this.timelineData, point.latitude, point.longitude, point.time)
            }
          }
          await this.saveTimeline()
          // 保存できてから、取り込んだ分だけネイティブ側のキューから消す
          await clearNativeTimelinePoints(points.at(-1)!.time)
        } catch (error) {
          console.error('ネイティブ側のタイムライン取り込みに失敗しました', error)
        } finally {
          this.timelineImporting = false
        }
      },
      /** 位置情報監視のコールバック */
      async watchPosition (position: {
        coords: {
          [key: string]: any
        }
      } | null) {
        if (this.diffSeconds(this.lastUpdateMyLocationTime) < 5) {
          // 5秒以内に更新があったら処理をキャンセル
          return false
        }
        // console.log('最終更新:', new Date(this.lastUpdateMyLocationTime))
        if (position) {
          const lat: number = position.coords.latitude
          const lng: number = position.coords.longitude
          this.lastGetLocation = [lat, lng]
          this.myLocation = [lat, lng]
          const lastGetMyLocationTime = new Date()
          localStorage.setItem('latlng', JSON.stringify(this.myLocation))
          this.myProfile.lastGetLocationTime = lastGetMyLocationTime
          this.myProfile.location = [lat, lng]

          const now = new Date()
          // if (this.isWithin10Seconds(this.lastUpdateMyLocationTime, now)) {
          //   console.log('10秒以内の位置情報更新はサーバーに送信しません')
          //   return
          // }
          this.lastUpdateMyLocationTime = now

          /** バッテリー情報を取得 */
          const info = await Device.getBatteryInfo()
          let batteryLevel = null
          let batteryCharging = null
          if (info.batteryLevel) {
            batteryLevel = info.batteryLevel * 100
            batteryCharging = info.isCharging
            this.myBatteryPersent = batteryLevel
            if (this.myProfile) {
              this.myProfile.battery = {
                parsent: info.batteryLevel * 100,
                chargingNow: batteryCharging,
              }
            }
          }
          this.chargeingNow = info.isCharging

          /**
           * タイムラインに記録する
           * 自分の記録なので、位置情報共有を止めている間も記録は続ける
           * （共有の判定より前に置くこと）
           */
          await this.recordTimelinePoint(lat, lng)

          // 位置情報共有の判定を行う
          if (!this.shouldShareLocation(lat, lng)) {
            console.log('位置情報共有の条件を満たしていません')
            return
          }

          if (this.myProfile && !this.myProfile.guest) {
            /** 取得した情報をサーバーに送信 */
            try {
              const res = await CapacitorHttp.post({
                url: 'https://api.nomadpulse.enoki.xyz/updateGeoLocation.php',
                headers: {
                  'Content-Type': 'application/json',
                  'id': this.myProfile.userId,
                  'token': this.myProfile.userToken ?? '',
                  'lat': String(lat),
                  'lng': String(lng),
                  'batteryLevel': String(batteryLevel),
                  'batteryCharging': String(batteryCharging),
                  'apiid': this.env.VUE_APP_API_ID,
                  'apitoken': this.env.VUE_APP_API_TOKEN,
                  'apipassword': this.env.VUE_APP_API_ACCESSKEY,
                },
              })
              if (res.status >= 200 && res.status < 300) {
                /** 送れたことをネイティブ側に伝える（届かなくなったらネイティブ側が代わりに送る） */
                markLocationSentByWeb()
              }
            } catch (error) {
              console.error(error)
              const res = await this.sendAjaxWithAuth(
                '/updateGeoLocation.php', {
                  id: this.myProfile.userId,
                  token: this.myProfile.userToken,
                  lat,
                  lng,
                  batteryLevel,
                  batteryCharging,
                },
              )
              if (!res || !res.body) {
                console.error('サーバー送信エラー', res)
              } else {
                markLocationSentByWeb()
              }
            }
          }
        }

        return
      },
      /** 現在地を取得し、地図の中心も移動 */
      async setCurrentPosition () {
        /** 仮で最後に取得した位置情報を地図の中心に設定 */
        this.leaflet.center = this.lastGetLocation
        /** バグるので0.5秒待つ */
        await setTimeout(() => {}, 500)
        this.leaflet.zoom = 15
      },
      /** 位置情報の許可を求める */
      async requestGeoPermission () {
        if (Capacitor.getPlatform() === 'web') {
          await Geolocation.getCurrentPosition()
          this.requestGeoPermissionDialog = false
          return
        }

        const permissions = await BackgroundRunner.requestPermissions({
          apis: ['geolocation', 'notifications'],
        })
        if (permissions.geolocation === 'granted') {
          this.setCurrentPosition()
        }

        this.requestGeoPermissionDialog = false

        /** バックグラウンドでの使用許可設定メソッドへの準備 */
        this.requestBackgroundDialog = true
      },
      /** 2地点間の距離（メートル）を計算 */
      calcDistance (latlng1: [number, number], latlng2: [number, number]) {
        const R = Math.PI / 180
        const lat1 = latlng1[0] * R
        const lat2 = latlng2[0] * R
        const lng1 = latlng1[1] * R
        const lng2 = latlng2[1] * R
        return 6371e3 * Math.acos(Math.sin(lat1) * Math.sin(lat2) + Math.cos(lat1) * Math.cos(lat2) * Math.cos(lng2 - lng1)) as number
      },
      /** バッテリーアイコンを選択 */
      chooseBatteryIcon (batteryPersent: number | undefined, chargingNow: boolean | undefined) {
        if (batteryPersent === undefined) {
          return 'mdi-battery-unknown'
        }
        let returnText = 'mdi-battery-'
        if (chargingNow) {
          returnText += 'charging-'
        }
        if (batteryPersent >= 95) {
          // 100%表示の時だけこれ
          return 'mdi-battery'
        } else if (batteryPersent >= 90) {
          return returnText + '90'
        } else if (batteryPersent >= 80) {
          return returnText + '80'
        } else if (batteryPersent >= 60) {
          return returnText + '60'
        } else if (batteryPersent >= 40) {
          return returnText + '40'
        } else if (batteryPersent >= 20) {
          return returnText + '20'
        } else {
          return returnText + '10'
        }
      },
      /** 秒比較 */
      diffSeconds (date: Date | null | undefined) {
        if (!date) {
          return 999_999
        }

        const now = new Date()
        /** 差分秒 */
        const diff = (now.getTime() - date.getTime()) / 1000
        return diff
      },
      /**
       * 画面表示用の経過秒数
       * clockNow を使うので、時間が経つと「◯分前」などの表示も自動で更新される
       */
      elapsedSeconds (date: Date | string | number | null | undefined) {
        if (!date) {
          return 999_999
        }
        const time = new Date(date).getTime()
        if (Number.isNaN(time)) {
          return 999_999
        }
        return (Math.max(this.clockNow, Date.now()) - time) / 1000
      },
      /** 現在時刻と位置情報を最後に取得した時間を比較 */
      diffLastGetTime (date: Date | string | number | null | undefined) {
        if (!date) {
          return ''
        }
        /** 差分秒 */
        const diff = this.elapsedSeconds(date)
        if (diff < 30) {
          return 'たった今'
        } else if (diff < 60) {
          return `${Math.floor(diff)}秒前`
        } else if (diff < 60 * 60) {
          return `${Math.floor(diff / 60)}分前`
        } else if (diff < 60 * 60 * 24) {
          return `${Math.floor(diff / 60 / 60)}時間前`
        } else {
          return `${Math.floor(diff / 60 / 60 / 24)}日前`
        }
      },
      openGoogleMaps (latlng: [
        number, number,
      ]) {
        this.openURL(
          `https://www.google.com/maps/search/?api=1&query=${latlng[0]},${latlng[1]}`,
        )
      },
      /** URLをブラウザで開く */
      async openURL (url: string) {
        await Browser.open({ url: url })
      },
      /** 位置情報のバックグラウンド追跡設定を開く */
      async requestBackground () {
        /** Androidでは Nomad Pulse だけの「バッテリー最適化を停止」画面を開く */
        const ignoring = await openBatteryOptimizationSettings()
        if (ignoring === null) {
          await NativeSettings.open({
            optionAndroid: AndroidSettings.BatteryOptimization,
            optionIOS: IOSSettings.App,
          })
        } else if (ignoring) {
          Toast.show({ text: 'バッテリーを「制限なし」に設定しました' })
        } else {
          Toast.show({ text: 'バッテリーが「制限なし」になっていません。設定画面から変更できます' })
        }
        this.requestBackgroundDialog = false
        this.setCurrentPosition()
      },
      /** 友達を検索 */
      async searchFriend (searchId: string) {
        searchId = searchId.replace('@', '')
        this.searchFriendLoading = true
        if (!searchId) {
          this.searchFriendErrorMessage = '検索するIDを入力してください'
          this.searchFriendLoading = false
          return
        }
        const userData = await this.getProfile(
          searchId,
          this.myProfile.userId,
          this.myProfile.userToken,
        )
        if (userData) {
          this.$router.push(`/user/${userData.userId}`)
        } else {
          this.searchFriendErrorMessage = '友達が見つかりませんでした'
          this.searchFriendLoading = false
          return
        }
        this.searchFriendLoading = false
      },
      /** 友達の位置情報を取得して更新 */
      async updateLocation () {
        const res = await this.sendAjaxWithAuth('/getMyFriendList.php', {
          id: this.myProfile?.userId,
          token: this.myProfile?.userToken,
          withLocation: true,
        })
        if (res && res.body && res.body.friendList) {
          const friendList = []
          // friend.friendProfileがdetailCardTargetに反映される
          for (const friend of res.body.friendList) {
            if (friend.status == 'friend' && friend.location) {
              friend.friendProfile.userId = friend.friendRealId
              friend.friendProfile.battery = {
                parsent: friend.location.batteryLevel,
                chargingNow: friend.location.batteryCharging ? true : false,
              }
              friend.friendProfile.location = [
                friend.location.lat,
                friend.location.lng,
              ]
              friend.friendProfile.lastGetLocationTime = new Date(friend.location.unixtime * 1000)
              friendList.push(friend)
            }
          }
          this.friendList = friendList
          localStorage.setItem('locationList', JSON.stringify(friendList))

          /**
           * 詳細カードで友達を表示中なら、新しく取得したデータに差し替える
           * （古いオブジェクトを持ったままだと、最終更新時刻・バッテリー・住所が更新されない）
           */
          const target: any = this.detailCardTarget
          if (target && target !== this.myProfile) {
            const updated = friendList.find((f: any) => f.friendProfile.userId === target.userId)
            if (updated) {
              this.detailCardTarget = updated.friendProfile
            }
          }
        }
      },
      /**
       * 2つのDateオブジェクトの差が10秒以内か判定する
       * @param {Date} date1 - 比較する1つ目の日付
       * @param {Date} date2 - 比較する2つ目の日付
       * @returns {boolean} 10秒以内ならtrue
       */
      isWithin10Seconds (date1: Date, date2: Date) {
        // 10秒 = 10000ミリ秒
        const diffInMilliseconds = Math.abs(date1.getTime() - date2.getTime())
        return diffInMilliseconds <= 10_000
      },
      /**
       * 緯度経度から住所を取得
       * @param lat 緯度
       * @param lng 経度
       */
      async getAddress (lat: number, lng: number) {
        const geoCodingUrl = new URL(
          'https://mreversegeocoder.gsi.go.jp/reverse-geocoder/LonLatToAddress',
        )
        geoCodingUrl.searchParams.set('lat', String(lat))
        geoCodingUrl.searchParams.set('lon', String(lng))
        return fetch(geoCodingUrl.toString())
          .then(res => res.json())
          .then(json => {
            const data = json.results
            const muniData = muniArray[data.muniCd]
            if (!muniData) {
              return '住所不明'
            }
            const splitedMuniData = muniData.split(',')
            const pref = splitedMuniData[1]
            const city = splitedMuniData[3]
            const address = data.lv01Nm
            return `${pref}${city}${address}`
          })
          .catch(() => {
            return null
          })
      },
      /** シェアダイアログ */
      async share (content: string, title = '') {
        await Share.share({
          url: content,
          title: title,
        })
      },
      /** 位置情報共有が許可されているかチェック */
      shouldShareLocation (lat: number, lng: number): boolean {
        // 一時停止中なら共有しない
        if (this.settings.location.pause) {
          return false
        }

        // 時間制限が有効な場合、現在時刻をチェック
        if (this.settings.location.shareTime.enabled && !this.isWithinTimeRange()) {
          return false
        }

        // 場所制限が有効な場合、距離をチェック
        if (this.settings.location.shareLocation.enabled && !this.isWithinLocationRange(lat, lng)) {
          return false
        }

        return true
      },
      /** 現在時刻が共有時間範囲内かチェック */
      isWithinTimeRange (): boolean {
        const now = new Date()
        const currentHour = now.getHours()
        const currentMin = now.getMinutes()
        const currentTime = currentHour * 60 + currentMin

        const startTime = this.settings.location.shareTime.start.hour * 60
          + this.settings.location.shareTime.start.min
        const endTime = this.settings.location.shareTime.end.hour * 60
          + this.settings.location.shareTime.end.min

        // 時間が日をまたぐ場合（例: 22:00～6:00）
        // eslint-disable-next-line unicorn/prefer-ternary
        if (startTime > endTime) {
          // 日をまたぐ場合: 開始時刻以降 または 終了時刻以前
          return currentTime >= startTime || currentTime <= endTime
        } else {
          // 通常の場合: 開始時刻以降 かつ 終了時刻以前
          return currentTime >= startTime && currentTime <= endTime
        }
      },
      /** 現在地が共有範囲内かチェック（距離計算） */
      isWithinLocationRange (lat: number, lng: number): boolean {
        const centerLat = this.settings.location.shareLocation.centerLatlng[0]
        const centerLng = this.settings.location.shareLocation.centerLatlng[1]
        const maxDistance = this.settings.location.shareLocation.distance

        // 中心座標が設定されていない場合は範囲外とみなす
        // eslint-disable-next-line @stylistic/no-mixed-operators
        if (centerLat === undefined || centerLng === undefined || centerLat === 0 && centerLng === 0) {
          return false
        }

        // Haversine公式で2点間の距離を計算（メートル）
        const R = 6_371_000 // 地球の半径（メートル）
        const dLat = (lat - centerLat) * Math.PI / 180
        const dLng = (lng - centerLng) * Math.PI / 180
        const a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
          + Math.cos(centerLat * Math.PI / 180) * Math.cos(lat * Math.PI / 180)
          * Math.sin(dLng / 2) * Math.sin(dLng / 2)
        const c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a))
        const distance = R * c

        return distance <= maxDistance
      },
    },
  }
</script>

<style lang="scss" scoped>
.timeline-dialog-body {
  flex: 1;
  min-height: 0;
}
.right-bottom-buttons {
  position: fixed;
  right: 16px;
  bottom: calc(16px + 4em);
  display: flex;
  flex-direction: column;
  gap: 8px;
  z-index: 1000;

  .current-button {
    background-color: white;
    border-radius: 50%;
    box-shadow: 0 2px 4px rgba(0, 0, 0, 0.3);
  }
}
.right-top-buttons {
  position: fixed;
  right: 16px;
  top: 16px;
  display: flex;
  flex-direction: column;
  gap: 8px;
  z-index: 1000;

  .account-button {
    border-radius: 50%;
    box-shadow: 0 2px 4px rgba(0, 0, 0, 0.3);
  }
}
.left-top-buttons {
  position: fixed;
  left: 16px;
  top: 16px;
  display: flex;
  flex-direction: column;
  gap: 8px;
  z-index: 1000;

  .account-button {
    border-radius: 50%;
    box-shadow: 0 2px 4px rgba(0, 0, 0, 0.3);
  }
}

.name-space {
  font-size: 16px;
  font-weight: 500;
  white-space: nowrap;
  -webkit-text-stroke: 2px black;
  paint-order: stroke;
  color: white;
  transition: all 1s;
}

.action-bar{
  position: fixed;
  bottom: 0;
  left: 0;
  background-color: rgb(var(--v-theme-surface));
  z-index: 500;
  width: 100%;
  align-items: center;
  box-shadow: 0 -2px 4px rgba(0, 0, 0, 0.3);
  .buttons{
    width: 100%;
    display: flex;
    flex-direction: row;
    align-items: center;
    justify-content: space-evenly;
    height: 4em;
    .button {
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      width: 6em;
      border-radius: 1em;
      height: 80%;
      cursor: pointer;
      color: rgb(var(--v-theme-on-surface));

      v-icon {
        font-size: 24px;
      }

      p {
        font-size: 10px;
        margin: 0;
        padding: 0;
      }
    }
  }
}

.options-list {
  .item {
    padding : 12px 16px;
    border-radius: 12px!important;
    margin: 8px 0;
    cursor: pointer;
    &:hover {
      background-color: rgba(var(--v-theme-primary), 0.1);
    }
    .icon-and-text {
      display: flex;
      flex-direction: row;
      align-items: center;
      gap: 16px;
      v-icon {
        font-size: 24px;
      }
    }
  }
}

.detail-card-target {
  .info{
    display: flex;
    flex-direction: row;
    align-items: center;
    gap: 1em;
    margin: 1em 0;
  }
}

.opacity05 {
  opacity: 0.7;
}
</style>
