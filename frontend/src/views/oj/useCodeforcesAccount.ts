import { computed, onMounted, onScopeDispose, shallowRef } from 'vue'
import {
  bindCodeforces, codeforcesPlatform, getOjLatestStatistics, getOjSyncStatus, listOjAccounts, listOjPlatforms,
  ojErrorMessage, queueOjSync, unbindOjAccount, type OjAccount, type OjPlatform, type OjSnapshot, type OjSyncStatus,
} from '../../api/oj.ts'
import { ApiError } from '../../api/request.ts'
import { useAuthSession } from '../../composables/useAuthSession.ts'

const pollIntervalMs = 4_000

/** 协调有效绑定、异步任务及其已发布的日终快照。 */
export function useCodeforcesAccount(userId: string) {
  const { withSession } = useAuthSession()
  const controller = new AbortController()
  const { signal } = controller
  const platform = shallowRef<OjPlatform | null>()
  const account = shallowRef<OjAccount | null>()
  const sync = shallowRef<OjSyncStatus>()
  const snapshot = shallowRef<OjSnapshot | null>()
  const error = shallowRef('')
  const statusError = shallowRef('')
  const statisticsError = shallowRef('')
  const pendingAction = shallowRef<'refresh' | 'bind' | 'sync' | 'unbind'>()
  let poll: ReturnType<typeof setTimeout> | undefined

  const syncStatus = computed(() => sync.value?.sync_status ?? account.value?.sync_status)
  const syncActive = computed(() => syncStatus.value === 'PENDING' || syncStatus.value === 'RUNNING')

  onScopeDispose(() => {
    clearTimeout(poll)
    controller.abort()
  })

  function setAccount(next: OjAccount | null) {
    if (next?.id !== account.value?.id) {
      sync.value = undefined
      snapshot.value = undefined
      statusError.value = ''
      statisticsError.value = ''
    }
    account.value = next
  }

  async function loadAccount() {
    const accounts = await withSession(token => listOjAccounts(token, userId, signal))
    setAccount(accounts.find(item => item.platform === codeforcesPlatform && item.binding_status === 'ACTIVE') ?? null)
  }

  async function readStatus(id: string) {
    try {
      sync.value = await withSession(token => getOjSyncStatus(token, id, signal))
      statusError.value = ''
    } catch (failure) {
      statusError.value = ojErrorMessage(failure)
    }
  }

  async function readSnapshot(id: string) {
    try {
      const latest = await withSession(token => getOjLatestStatistics(token, userId, signal))
      snapshot.value = latest.platforms.find(item => item.account_id === id && item.platform === codeforcesPlatform) ?? null
      statisticsError.value = ''
    } catch (failure) {
      statisticsError.value = ojErrorMessage(failure)
    }
  }

  async function loadDetails() {
    if (!account.value) return
    await readStatus(account.value.id)
    // 任务可能在绑定列表和状态查询之间发布资料，重新读取同一绑定的 Rating。
    if (sync.value?.sync_status === 'SUCCESS' && sync.value.updated_at !== account.value.updated_at) {
      await loadAccount()
    }
    if (account.value) await readSnapshot(account.value.id)
  }

  async function pollStatus() {
    if (!account.value) return
    await readStatus(account.value.id)
    if (!statusError.value && !syncActive.value) {
      await loadAccount()
      if (account.value) await readSnapshot(account.value.id)
    }
  }

  /** 每次仅执行一组请求，面板关闭时取消请求与轮询。 */
  async function run(action: NonNullable<typeof pendingAction.value>, operation: () => Promise<void>) {
    if (signal.aborted || pendingAction.value) return
    clearTimeout(poll)
    pendingAction.value = action
    error.value = ''
    try {
      await operation()
    } catch (failure) {
      if (!signal.aborted) error.value = ojErrorMessage(failure)
    } finally {
      pendingAction.value = undefined
      if (!signal.aborted && syncActive.value && !statusError.value && !error.value) {
        poll = setTimeout(() => void run('refresh', pollStatus), pollIntervalMs)
      }
    }
  }

  function refresh() {
    return run('refresh', async () => {
      const results = await Promise.allSettled([
        loadAccount(),
        withSession(token => listOjPlatforms(token, signal)).then(platforms => {
          platform.value = platforms.find(item => item.platform === codeforcesPlatform) ?? null
        }),
      ])
      if (results[0].status === 'rejected') throw results[0].reason
      await loadDetails()
      if (results[1].status === 'rejected') throw results[1].reason
    })
  }

  function bind(identifier: string) {
    return run('bind', async () => {
      setAccount(await withSession(token => bindCodeforces(token, userId, identifier, signal)))
      await loadDetails()
    })
  }

  function startSync() {
    const current = account.value
    if (!current || syncActive.value) return
    return run('sync', async () => {
      try {
        const queued = await withSession(token => queueOjSync(token, current.id, signal))
        account.value = { ...current, sync_status: queued.sync_status }
        sync.value = undefined
      } catch (failure) {
        if (!(failure instanceof ApiError) || failure.code !== 'SYNC_IN_PROGRESS') throw failure
      }
      await loadDetails()
    })
  }

  function unbind() {
    const current = account.value
    if (!current) return
    return run('unbind', async () => {
      await withSession(token => unbindOjAccount(token, current.id, signal))
      setAccount(null)
    })
  }

  onMounted(refresh)

  return { platform, account, sync, snapshot, syncStatus, syncActive, error, statusError, statisticsError,
    pendingAction, refresh, bind, startSync, unbind }
}
