<template lang="pug">
v-card(
  style="width: 100%; height: 100%; display: flex; flex-direction: column;"
  )
  v-card-actions
    p.ml-2(style="font-size: 1.3em") コイン
    v-spacer
    v-btn(
      text
      @click="$router.back()"
      icon="mdi-close"
      )
  v-card-text(style="flex: 1; min-height: 0; overflow-y: auto;")
    //- ゲストはコインが貯まらない
    template(v-if="isGuest")
      .coin-balance
        v-icon(size="48" color="amber-darken-2") mdi-circle-multiple
        p.balance ゲストでは貯まりません
      p.description ログインすると、タイムラインに記録された移動距離に応じてコインが貯まります。
      v-btn.my-4(
        text
        @click="$router.push('/login')"
        prepend-icon="mdi-login"
        style="background-color: rgb(var(--v-theme-primary)); color: white; width: 100%;"
        ) ログイン
    template(v-else)
      .coin-balance
        v-icon(size="48" color="amber-darken-2") mdi-circle-multiple
        p.balance {{ coin ? coin.balance.toLocaleString() : '―' }}
        p.unit コイン
        p.title-badge(v-if="bonusProgress?.title.current") 称号「{{ bonusProgress.title.current.title }}」
        p.description(v-if="bonusProgress?.title.next")
          | 次の称号「{{ bonusProgress.title.next.title }}」まであと {{ Math.max(0, bonusProgress.title.next.km - (coin ? coin.totalDistanceM / 1000 : 0)).toFixed(1) }} km
      .coin-stats
        .stat
          p.label 累計移動距離
          p.value {{ coin ? (coin.totalDistanceM / 1000).toFixed(1) + ' km' : '―' }}
        .stat
          p.label 次の1コインまで
          p.value {{ coin ? 'あと ' + (1000 - coin.remainderM).toLocaleString() + ' m' : '―' }}
        .stat
          p.label 獲得した累計
          p.value {{ coin ? coin.earnedCoins.toLocaleString() + ' コイン' : '―' }}
      p.sync-status(v-if="syncing")
        v-progress-circular(indeterminate size="16" width="2" color="primary")
        span 最新の残高を取得中…
      .sync-error(v-else-if="syncError")
        p 最新の残高を取得できませんでした（表示は前回取得分です）
        v-btn(
          text
          size="small"
          prepend-icon="mdi-refresh"
          @click="refreshCoin"
          ) 再試行
    .section
      p.section-title コインの貯め方
      ul
        li タイムラインに記録された移動距離が正です
        li 1km 移動するごとに 1コイン貯まります
        li 1km に満たない端数は繰り越されます
        li 異常な速度（250km/h 超）の区間は対象外です
        li タイムラインを削除しても、獲得済みのコインは減りません
        li ゲストでは貯まりません（ログインが必要です）
        li ログインボーナス: 毎日最初にアプリを開くと500コイン（日本時間の日付で1日1回）
    .section
      p.section-title 複数端末でログインしている場合
      ul
        li 一日単位で、移動距離の多い方の端末のデータを採用します
        li タイムラインの表示とコインは、採用された端末の分だけが対象です
        li 採用されなかった端末の記録も保存されており、その日の距離で逆転すれば採用が切り替わります
        li 日付は日本時間で数え、深夜を跨ぐ移動は開始日に数えます
      template(v-if="!isGuest")
        p.device-info この端末: {{ myDeviceShort }}{{ deviceNames[myDeviceShort] ? '（' + deviceNames[myDeviceShort] + '）' : '' }}
        template(v-if="recentDays.length > 0")
          p.device-info 直近の採用状況（この端末が採用されている日）
          .day-list
            .day-row(v-for="day in recentDays" :key="day.date")
              span.date {{ day.date }}
              v-chip(
                size="small"
                :color="day.adopted ? 'primary' : undefined"
                :variant="day.adopted ? 'flat' : 'outlined'"
                ) {{ day.adopted ? 'この端末' : (deviceNames[day.deviceShort] ?? day.deviceShort) }}
          p.description(v-if="notAdoptedDays > 0")
            | この端末の記録が採用されていない日が {{ notAdoptedDays }} 日あります。その日の表示とコインは、採用された端末の分が対象です。
        p.description(v-else) 採用状況のデータはまだありません。同期が完了すると表示されます。
    .section
      p.section-title 距離ボーナスとマイルストーン
      ul
        li 累計移動距離マイルストーン: 10kmで100、50kmで300、100kmで500、500kmで2,000、1,000kmで5,000、5,000kmで20,000、10,000kmで50,000コイン。以降は10,000kmごとに50,000コイン（各1回だけ。既に走った分は初回同期でまとめて付与されます）
        li 日次ボーナス: 1日10km以上で+50コイン、1日50km以上で+200コイン（大きい方のみ。10kmのあと同日50kmに届いたら差額+150コイン）
        li 週間ボーナス: 月曜から始まる1週間で100km以上走ると+500コイン
        li 連続記録: 記録のある日が7日連続で+500コイン、30日連続で+3,000コイン（途切れて再び連続になれば再び貰えます）
        li 称号: 累計100km「ウォーカー」、1,000km「ノマド」、10,000km「レジェンド」
        li 日付は日本時間で数えます。日次・週間ボーナスは直近31日分が判定対象です
      template(v-if="!isGuest && bonusProgress")
        .coin-stats
          .stat
            p.label 今日の距離
            p.value {{ (bonusProgress.todayDistanceM / 1000).toFixed(1) }} km
          .stat
            p.label 今週の距離
            p.value {{ (bonusProgress.weekDistanceM / 1000).toFixed(1) }} km
          .stat
            p.label 連続記録
            p.value {{ bonusProgress.streakDays }} 日
        p.description(v-if="bonusProgress.nextMilestone")
          | 次のマイルストーン: 累計{{ bonusProgress.nextMilestone.km.toLocaleString() }}kmで{{ bonusProgress.nextMilestone.coins.toLocaleString() }}コイン（あと {{ Math.max(0, bonusProgress.nextMilestone.km - (coin ? coin.totalDistanceM / 1000 : 0)).toFixed(1) }} km）
        .day-list
          .day-row(v-for="m in bonusProgress.milestones" :key="m.km")
            span.date 累計{{ m.km.toLocaleString() }}km
            v-chip(
              size="small"
              :color="m.achieved ? 'primary' : undefined"
              :variant="m.achieved ? 'flat' : 'outlined'"
              ) {{ m.achieved ? '達成済み +' : '+' }}{{ m.coins.toLocaleString() }}コイン
    .section
      p.section-title 招待特典
      ul
        li 自分の招待コードを友達が使うと、使った側に即時1,000コイン
        li 招待した側は、相手の累計移動距離が10kmに到達した時点で2,000コイン
        li 招待コードを入力できるのは、登録から1ヶ月以内に1回だけです
      template(v-if="isGuest")
        p.description ログインすると自分の招待コードが表示されます。
      template(v-else-if="inviteInfo")
        .invite-code
          p.code {{ inviteInfo.code }}
          v-btn(
            text
            prepend-icon="mdi-share-variant"
            @click="shareInviteCode"
            ) 共有
          v-btn(
            text
            prepend-icon="mdi-content-copy"
            @click="copyInviteCode"
            ) コピー
        template(v-if="inviteInfo.usedInvite")
          p.description 招待コードは使用済みです（{{ inviteInfo.usedInvite.inviterUserId ?? '不明' }} さんのコード）。
        template(v-else-if="inviteInfo.canUseInviteCode")
          p.description 招待コードを持っている場合は、{{ formatDate(inviteInfo.inputDeadline) }} までに入力できます。
          .invite-input
            v-text-field(
              v-model="inviteCodeInput"
              label="招待コード"
              maxlength="8"
              counter="8"
              density="compact"
              hide-details
              style="text-transform: uppercase;"
              )
            v-btn(
              text
              :disabled="inviteCodeInput.trim().length !== 8 || usingInviteCode"
              :loading="usingInviteCode"
              @click="submitInviteCode"
              style="background-color: rgb(var(--v-theme-primary)); color: white;"
              ) 使う
          p.invite-error(v-if="inviteError") {{ inviteError }}
        p.description(v-else) 招待コードの入力期間（登録から1ヶ月）が過ぎています。
        template(v-if="inviteInfo.invitees.length > 0")
          p.device-info 招待した人（{{ inviteInfo.invitees.length }}人）
          .day-list
            .day-row(v-for="(invitee, i) in inviteInfo.invitees" :key="i")
              span.date {{ invitee.userId ?? '不明' }}（{{ formatDate(invitee.accountCreatedAt) }}登録・累計{{ (invitee.totalDistanceM / 1000).toFixed(1) }}km）
              v-chip(
                size="small"
                :color="invitee.rewarded ? 'primary' : undefined"
                :variant="invitee.rewarded ? 'flat' : 'outlined'"
                ) {{ invitee.rewarded ? '特典付与済み' : '10km到達待ち' }}
      p.description(v-else-if="inviteError") 招待情報を取得できませんでした。
        v-btn(text size="small" prepend-icon="mdi-refresh" @click="loadInviteInfo") 再試行
      p.description(v-else) 招待情報を取得中…
</template>

<script lang="ts">
  import { Toast } from '@capacitor/toast'
  import { fetchInviteInfo, type InviteInfo, useInviteCode } from '@/js/invite'
  import { loadTimelineFile } from '@/js/timelineExport'
  import {
    type BonusProgress,
    type CoinInfo,
    getCachedSyncInfo,
    getDeviceShort,
    syncTimeline,
  } from '@/js/timelineSync'
  import { useMyProfileStore } from '@/stores/myProfile'

  export default {
    name: 'CoinPage',
    data () {
      return {
        myProfile: useMyProfileStore(),
        coin: null as CoinInfo | null,
        adoptedDeviceByDay: {} as Record<string, string>,
        deviceNames: {} as Record<string, string>,
        adoptedDays: 0,
        notAdoptedDays: 0,
        myDeviceShort: getDeviceShort(),
        syncing: false,
        syncError: false,
        bonusProgress: null as BonusProgress | null,
        inviteInfo: null as InviteInfo | null,
        inviteCodeInput: '',
        inviteError: '',
        usingInviteCode: false,
      }
    },
    computed: {
      isGuest (): boolean {
        return !this.myProfile || this.myProfile.guest || !this.myProfile.userId || !this.myProfile.userToken
      },
      /** 直近14日の採用状況（新しい順） */
      recentDays (): { date: string, deviceShort: string, adopted: boolean }[] {
        return Object.entries(this.adoptedDeviceByDay)
          // eslint-disable-next-line unicorn/no-array-sort
          .sort((a, b) => b[0].localeCompare(a[0]))
          .slice(0, 14)
          .map(([date, deviceShort]) => ({
            date,
            deviceShort,
            adopted: deviceShort === this.myDeviceShort,
          }))
      },
    },
    async mounted () {
      if (this.isGuest) {
        return
      }
      // 前回取得分を先に出してから、同期して最新にする
      const cached = getCachedSyncInfo(this.myProfile.userId)
      this.coin = cached.coin
      this.adoptedDeviceByDay = cached.adoptedDeviceByDay
      this.deviceNames = cached.deviceNames
      this.adoptedDays = cached.adoptedDays
      this.notAdoptedDays = cached.notAdoptedDays
      this.bonusProgress = cached.bonusProgress
      await Promise.all([this.refreshCoin(), this.loadInviteInfo()])
    },
    methods: {
      /** タイムラインを1回同期して残高と採用状況を最新にする */
      async refreshCoin () {
        if (this.isGuest || this.syncing) {
          return
        }
        this.syncing = true
        this.syncError = false
        try {
          const entries = await loadTimelineFile()
          const result = await syncTimeline(entries, this.myProfile.userId, this.myProfile.userToken!)
          this.coin = result.coin
          if (result.loginBonus?.granted) {
            Toast.show({ text: `ログインボーナス ${result.loginBonus.coins.toLocaleString()}コイン` })
          }
          for (const bonus of result.bonuses ?? []) {
            Toast.show({ text: `${bonus.label} +${bonus.coins.toLocaleString()}コイン` })
          }
          this.bonusProgress = result.bonusProgress
          this.adoptedDeviceByDay = result.adoptedDeviceByDay
          this.deviceNames = result.deviceNames
          this.adoptedDays = result.adoptedDays
          this.notAdoptedDays = result.notAdoptedDays
        } catch (error) {
          console.error('コイン残高の取得に失敗しました', error)
          this.syncError = true
        } finally {
          this.syncing = false
        }
      },
      /** 自分の招待コードと招待状況を取得する */
      async loadInviteInfo () {
        if (this.isGuest) {
          return
        }
        try {
          this.inviteInfo = await fetchInviteInfo(this.myProfile.userId, this.myProfile.userToken!)
          this.inviteError = ''
        } catch (error) {
          console.error('招待情報の取得に失敗しました', error)
          if (!this.inviteInfo) {
            this.inviteError = '招待情報を取得できませんでした'
          }
        }
      },
      /** 招待コードを共有する（Web Share API、無ければコピー） */
      async shareInviteCode () {
        if (!this.inviteInfo) {
          return
        }
        const text = `Nomad Pulseの招待コード: ${this.inviteInfo.code}（使うと1,000コイン貰えます）`
        if (navigator.share) {
          try {
            await navigator.share({ title: 'Nomad Pulse 招待コード', text })
            return
          } catch {
            // 共有をキャンセルした場合はコピーに切り替えない
            return
          }
        }
        await this.copyInviteCode()
      },
      async copyInviteCode () {
        if (!this.inviteInfo) {
          return
        }
        try {
          await navigator.clipboard.writeText(this.inviteInfo.code)
          Toast.show({ text: '招待コードをコピーしました' })
        } catch (error) {
          console.error('招待コードのコピーに失敗しました', error)
          Toast.show({ text: 'コピーできませんでした' })
        }
      },
      /** 入力された招待コードを使う */
      async submitInviteCode () {
        if (this.isGuest || this.usingInviteCode) {
          return
        }
        this.usingInviteCode = true
        this.inviteError = ''
        try {
          const result = await useInviteCode(
            this.myProfile.userId,
            this.myProfile.userToken!,
            this.inviteCodeInput,
          )
          Toast.show({ text: `招待特典 ${result.bonusCoins.toLocaleString()}コイン` })
          if (result.balance !== null && this.coin) {
            this.coin = { ...this.coin, balance: result.balance }
          }
          this.inviteCodeInput = ''
          await this.loadInviteInfo()
        } catch (error: any) {
          console.error('招待コードの使用に失敗しました', error)
          const messages: Record<number, string> = {
            4101: '招待コードの形式が正しくありません（8文字の英数字）',
            4102: '招待コードは既に使用済みです',
            4104: '招待コードの入力期間（登録から1ヶ月）が過ぎています',
            4105: 'その招待コードは存在しません',
            4106: '自分の招待コードは使えません',
          }
          this.inviteError = messages[error?.errCode] ?? '招待コードを使えませんでした。通信状態を確認して再試行してください'
        } finally {
          this.usingInviteCode = false
        }
      },
      /** unixtimeを YYYY/MM/DD 表示にする */
      formatDate (unixtime: number): string {
        const d = new Date(unixtime * 1000)
        return `${d.getFullYear()}/${d.getMonth() + 1}/${d.getDate()}`
      },
    },
  }
</script>

<style lang="scss" scoped>
  .coin-balance {
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 0.25em;
    margin: 1em 0;
    .balance {
      font-size: 2.5em;
      font-weight: bold;
      margin: 0;
      line-height: 1.1;
    }
    .unit {
      margin: 0;
      color: #666;
    }
  }
  .coin-stats {
    display: flex;
    justify-content: space-evenly;
    gap: 1em;
    margin-bottom: 1em;
    .stat {
      text-align: center;
      .label {
        font-size: 0.8em;
        color: #666;
        margin: 0;
      }
      .value {
        font-weight: bold;
        margin: 0;
      }
    }
  }
  .sync-status {
    display: flex;
    align-items: center;
    justify-content: center;
    gap: 8px;
    color: #666;
    font-size: 0.9em;
  }
  .sync-error {
    text-align: center;
    color: rgb(var(--v-theme-error));
    font-size: 0.9em;
    p {
      margin: 0;
    }
  }
  .title-badge {
    margin: 0;
    font-weight: bold;
    color: rgb(var(--v-theme-primary));
  }
  .invite-code {
    display: flex;
    align-items: center;
    gap: 0.5em;
    margin: 0.5em 0;
    .code {
      font-size: 1.6em;
      font-weight: bold;
      letter-spacing: 0.2em;
      margin: 0;
    }
  }
  .invite-input {
    display: flex;
    align-items: center;
    gap: 0.5em;
    margin: 0.5em 0;
  }
  .invite-error {
    color: rgb(var(--v-theme-error));
    font-size: 0.9em;
  }
  .section {
    margin-top: 1.5em;
    .section-title {
      font-weight: bold;
      font-size: 1.1em;
      margin-bottom: 0.5em;
    }
    ul {
      margin: 0;
      padding-left: 1.4em;
      li {
        margin: 0.3em 0;
      }
    }
    .description {
      color: #666;
      font-size: 0.9em;
    }
    .device-info {
      margin: 0.8em 0 0.4em;
      font-size: 0.9em;
    }
    .day-list {
      display: flex;
      flex-direction: column;
      gap: 0.4em;
      .day-row {
        display: flex;
        align-items: center;
        justify-content: space-between;
        .date {
          font-size: 0.9em;
        }
      }
    }
  }
</style>
