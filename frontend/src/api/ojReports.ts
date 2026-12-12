import { ojErrorMessage, ojRequest } from './oj.ts'
import { ApiError } from './request.ts'

export const reportPlatforms = {
  CODEFORCES: 'Codeforces',
  LUOGU: '洛谷',
  NOWCODER: '牛客',
  ATCODER: 'AtCoder',
  LEETCODE: 'LeetCode',
  HUTOJ: 'HUTOJ',
  QOJ: 'QOJ',
  OTHER: '其他',
} as const

export type ReportPlatform = keyof typeof reportPlatforms

interface ReportAccount {
  platform: ReportPlatform
  oj_username: string
}

interface ReportFilter {
  platform?: ReportPlatform
  account_id?: string
  date_from?: string
  date_to?: string
}

interface DailyValues {
  statistic_date: string
  daily_submissions: number | null
  daily_solved: number | null
  rating: number | null
}

export interface DailyReport extends ReportAccount, DailyValues {
  account_id: string
  source: 'AUTO' | 'MANUAL' | null
  updated_at: string | null
  coverage: 'COMPLETE' | 'PARTIAL' | 'MISSING'
}

export interface DailyInput extends ReportAccount, DailyValues {
  daily_submissions: number
  daily_solved: number
}

export interface ContestInput {
  contest_name: string
  contest_date: string
  solved_count: number | null
  total_problems: number | null
  contest_url: string | null
  upsolved_count: number
}

export interface ContestReport extends ReportAccount, ContestInput {
  account_id: string
  report_id: string
  contest_id: string | null
  contest_start_at: string | null
  contest_end_at: string | null
  participant_type: 'OFFICIAL' | 'VIRTUAL' | 'PRACTICE' | 'OUT_OF_COMPETITION' | 'MANAGER' | 'OTHER' | 'UNKNOWN'
  contest_rank: number | null
  penalty: number | null
  score: number | null
  old_rating: number | null
  new_rating: number | null
  source: 'MANUAL'
  updated_at: string
}

const paths = { daily: '/oj-reports/daily', contests: '/oj-reports/contests' } as const

function listPath(path: typeof paths[keyof typeof paths], filter: ReportFilter): `/${string}` {
  const params = new URLSearchParams()
  if (filter.platform) params.set('platform', filter.platform)
  if (filter.account_id) params.set('account_id', filter.account_id)
  if (filter.date_from) params.set('date_from', filter.date_from)
  if (filter.date_to) params.set('date_to', filter.date_to)
  return params.size ? `${path}?${params}` : path
}

export function listDailyReports(token: string, filter: ReportFilter, signal: AbortSignal) {
  return ojRequest<DailyReport[]>(listPath(paths.daily, filter), token, { signal })
}

export function saveDailyReport(token: string, input: DailyInput, signal: AbortSignal) {
  return ojRequest<DailyReport>(paths.daily, token, { method: 'PUT', body: JSON.stringify(input), signal })
}

export function refreshDailyReport(token: string, accountId: string, date: string, signal: AbortSignal) {
  return ojRequest<{ account_id: string; sync_status: 'PENDING' | 'RUNNING' }>(`${paths.daily}/refresh`, token, {
    method: 'POST', body: JSON.stringify({ account_id: accountId, statistic_date: date }), signal,
  })
}

export function listContestReports(token: string, filter: ReportFilter, signal: AbortSignal) {
  return ojRequest<ContestReport[]>(listPath(paths.contests, filter), token, { signal })
}

export function createContestReport(token: string, input: ContestInput & ReportAccount, signal: AbortSignal) {
  return ojRequest<ContestReport>(paths.contests, token, { method: 'POST', body: JSON.stringify(input), signal })
}

export function updateContestReport(token: string, reportId: string, input: Partial<ContestInput>, signal: AbortSignal) {
  return ojRequest<ContestReport>(`${paths.contests}/${encodeURIComponent(reportId)}`, token, {
    method: 'PATCH', body: JSON.stringify(input), signal,
  })
}

const reportErrors: Partial<Record<string, string>> = {
  INVALID_PLATFORM: '请选择支持填报的 OJ 平台。',
  INVALID_IDENTIFIER: '请输入 1–128 个字符的 OJ 用户名，请去掉空格和链接。',
  INVALID_REQUEST: '填报内容不符合接口要求，请检查填写的日期、账号和数值。',
  INVALID_DATE_RANGE: '请选择有效的上海统计日期。自动获取只支持已结束的日期。',
  CONTEST_REPORT_NOT_FOUND: '找不到这条比赛补录，请重新读取。',
  CONTEST_ALREADY_REPORTED: '同账号和参赛方式已有该外部比赛的补录。',
  SYNC_IN_PROGRESS: '该绑定已有同步任务，请在任务结束后重试。',
  DAILY_COVERAGE_INCOMPLETE: 'Codeforces 对该统计日的数据覆盖不足。',
}

export function reportErrorMessage(error: unknown): string {
  if (error instanceof ApiError && Object.hasOwn(reportErrors, error.code)) {
    return reportErrors[error.code] ?? ojErrorMessage(error)
  }
  return ojErrorMessage(error)
}
