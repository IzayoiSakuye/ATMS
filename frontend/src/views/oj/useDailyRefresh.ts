import { onScopeDispose, shallowRef, watch } from 'vue'
import { getOjSyncStatus, type OjAccount } from '../../api/oj.ts'
import { listDailyReports, refreshDailyReport, reportErrorMessage } from '../../api/ojReports.ts'
import { ApiError } from '../../api/request.ts'
import { useAuthSession } from '../../composables/useAuthSession.ts'

interface RefreshTarget {
  accountId: string
  username: string
  date: string
}

export function useDailyRefresh(
  binding: () => OjAccount | null | undefined,
  onSettled: (target: RefreshTarget) => void,
  onStatusChange: () => void,
) {
  const { withSession } = useAuthSession()
  const target = shallowRef<RefreshTarget>()
  const pending = shallowRef(false)
  const awaitingStatus = shallowRef(false)
  const message = shallowRef('')
  const error = shallowRef('')
  let controller: AbortController | undefined
  let timer: ReturnType<typeof setTimeout> | undefined

  function clear() {
    controller?.abort()
    clearTimeout(timer)
    target.value = undefined
    pending.value = false
    awaitingStatus.value = false
    message.value = ''
    error.value = ''
  }

  watch([() => binding()?.id, () => binding()?.oj_username.toLowerCase()], clear, { flush: 'sync' })
  onScopeDispose(clear)

  async function readStatus(current: RefreshTarget, signal: AbortSignal) {
    try {
      const status = await withSession(token => getOjSyncStatus(token, current.accountId, signal))
      if (signal.aborted) return
      if (status.sync_status === 'PENDING' || status.sync_status === 'RUNNING') {
        message.value = '正在自动获取，可以继续手填。'
        timer = setTimeout(() => void readStatus(current, signal), 4_000)
        return
      }

      awaitingStatus.value = false
      onStatusChange()
      if (status.sync_status === 'FAILED') {
        error.value = status.last_error_code
          ? reportErrorMessage(new ApiError(status.last_error_code, status.last_error_message ?? '自动获取失败'))
          : '自动获取失败。'
      }
      try {
        await withSession(token => listDailyReports(token, {
          platform: 'CODEFORCES', account_id: current.accountId, date_from: current.date, date_to: current.date,
        }, signal))
      } catch (failure) {
        if (signal.aborted) return
        error.value += '读取生效日报失败。' + reportErrorMessage(failure)
      }
      if (signal.aborted) return
      message.value = error.value ? '' : '同步已结束，请查看该日的生效日报。'
      pending.value = false
      onSettled(current)
    } catch (failure) {
      if (signal.aborted) return
      message.value = ''
      error.value = '读取同步状态失败。' + reportErrorMessage(failure)
      pending.value = false
      onSettled(current)
    }
  }

  async function start(account: OjAccount, date: string) {
    if (pending.value || awaitingStatus.value) return
    clear()
    const current = { accountId: account.id, username: account.oj_username, date }
    const { signal } = controller = new AbortController()
    target.value = current
    pending.value = true
    message.value = '正在请求自动获取…'
    try {
      await withSession(token => refreshDailyReport(token, account.id, date, signal))
      if (signal.aborted) return
      awaitingStatus.value = true
      onStatusChange()
      await readStatus(current, signal)
    } catch (failure) {
      if (signal.aborted) return
      message.value = ''
      error.value = reportErrorMessage(failure)
      pending.value = false
      onStatusChange()
      onSettled(current)
    }
  }

  function retryStatus() {
    if (!target.value || !controller || pending.value || !awaitingStatus.value) return
    pending.value = true
    error.value = ''
    message.value = '正在读取同步状态…'
    void readStatus(target.value, controller.signal)
  }

  return { target, pending, awaitingStatus, message, error, start, retryStatus }
}
