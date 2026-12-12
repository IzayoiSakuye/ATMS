import { authErrorMessage } from './auth.ts'
import { ApiError, request } from './request.ts'

export const codeforcesPlatform = 'CODEFORCES'

type Platform = typeof codeforcesPlatform
export type SyncStatus = 'PENDING' | 'RUNNING' | 'SUCCESS' | 'FAILED'

export interface OjPlatform {
  platform: Platform
  display_name: string
  identifier_type: 'HANDLE'
  identifier_label: string
  auto_sync_supported: boolean
  capabilities: string[]
}

export interface OjAccount {
  id: string
  user_id: string
  platform: Platform
  identifier: string
  oj_username: string
  oj_user_id: string | null
  current_rating: number | null
  max_rating: number | null
  rating_title: string | null
  binding_status: 'ACTIVE' | 'UNBOUND'
  sync_status: SyncStatus
  history_complete: boolean
  created_at: string
  updated_at: string
}

interface QueuedSync {
  account_id: string
  sync_status: 'PENDING'
}

export interface OjSyncStatus {
  account_id: string
  sync_status: SyncStatus
  history_complete: boolean
  updated_at: string
  submission_covered_from: string | null
  submission_covered_until: string | null
  rating_covered_from: string | null
  rating_covered_until: string | null
  last_error_code: string | null
  last_error_message: string | null
}

export interface OjSnapshot {
  account_id: string
  platform: Platform
  statistic_date: string
  total_solved: number | null
  total_submissions: number | null
  rating: number | null
  difficulty_distribution: Record<string, number> | null
  source: 'AUTO'
  data_complete: boolean
  updated_at: string
}

interface OjLatestStatistics {
  user_id: string
  platforms: OjSnapshot[]
  total_solved: number | null
  total_submissions: number | null
  data_complete: boolean
}

const errorMessages: Partial<Record<string, string>> = {
  INVALID_PLATFORM: '当前服务不支持 Codeforces。',
  INVALID_IDENTIFIER: '请输入有效的 Codeforces Handle。',
  EXTERNAL_ACCOUNT_NOT_FOUND: '找不到该 Codeforces 账号，请核对 Handle。',
  OJ_ACCOUNT_NOT_FOUND: '找不到该绑定，请刷新查看当前绑定。',
  ACCOUNT_UNBOUND: '该账号已解绑。',
  OJ_ACCOUNT_ALREADY_BOUND: '该 Codeforces 账号已被其他成员绑定。',
  PLATFORM_ALREADY_BOUND: '当前用户已有 Codeforces 绑定，请刷新查看。',
  OJ_API_ERROR: 'Codeforces 服务暂时无法访问，请稍后重试。',
  OJ_INVALID_RESPONSE: 'Codeforces 响应异常，请稍后重试。',
  OJ_RATE_LIMITED: 'Codeforces 请求受限，请稍后重试。',
  OJ_API_TIMEOUT: 'Codeforces 请求超时，请稍后重试。',
}

/** 展示 OJ 业务错误，共用现有会话和网络错误提示。 */
export function ojErrorMessage(error: unknown): string {
  if (error instanceof ApiError && Object.hasOwn(errorMessages, error.code)) {
    return errorMessages[error.code] ?? authErrorMessage(error)
  }
  return authErrorMessage(error)
}

export async function ojRequest<T>(path: `/${string}`, token: string, options: RequestInit): Promise<T> {
  const data = await request<T>(path, options, token)
  if (data == null) throw new ApiError('INVALID_RESPONSE', 'OJ 响应缺少数据')
  return data
}

function userAccountsPath(userId: string): `/${string}` {
  return `/users/${encodeURIComponent(userId)}/oj-accounts`
}

export function listOjPlatforms(token: string, signal: AbortSignal) {
  return ojRequest<OjPlatform[]>('/oj-platforms', token, { signal })
}

export function listOjAccounts(token: string, userId: string, signal: AbortSignal, includeUnbound = false) {
  const path = userAccountsPath(userId)
  return ojRequest<OjAccount[]>(includeUnbound ? `${path}?include_unbound=true` : path, token, { signal })
}

export function bindCodeforces(token: string, userId: string, identifier: string, signal: AbortSignal) {
  return ojRequest<OjAccount>(userAccountsPath(userId), token, {
    method: 'POST',
    body: JSON.stringify({ platform: codeforcesPlatform, identifier }),
    signal,
  })
}

export async function unbindOjAccount(token: string, accountId: string, signal: AbortSignal) {
  await request<never>(`/oj-accounts/${encodeURIComponent(accountId)}`, { method: 'DELETE', signal }, token)
}

export function queueOjSync(token: string, accountId: string, signal: AbortSignal) {
  return ojRequest<QueuedSync>(`/oj-accounts/${encodeURIComponent(accountId)}/sync`, token, { method: 'POST', signal })
}

export function getOjSyncStatus(token: string, accountId: string, signal: AbortSignal) {
  return ojRequest<OjSyncStatus>(`/oj-accounts/${encodeURIComponent(accountId)}/sync-status`, token, { signal })
}

export function getOjLatestStatistics(token: string, userId: string, signal: AbortSignal) {
  return ojRequest<OjLatestStatistics>(
    `/statistics/${encodeURIComponent(userId)}/latest?platform=${codeforcesPlatform}`, token, { signal },
  )
}
