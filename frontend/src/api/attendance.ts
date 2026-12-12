import { authErrorMessage } from './auth.ts'
import { ApiError, request } from './request.ts'

export type SessionStatus = 'SCHEDULED' | 'ACTIVE' | 'CLOSED' | 'CANCELLED'
export type AttendanceStatus = 'PENDING' | 'PRESENT' | 'LATE' | 'ABSENT' | 'LEAVE'

export interface AttendanceRecord {
  id: string
  user_id: string
  session_id: string
  status: AttendanceStatus
  check_in_at: string | null
}

export interface AttendanceHistory extends AttendanceRecord {
  session_title: string
  session_start_at: string
  session_status: SessionStatus
}

export interface AttendanceSession {
  id: string
  title: string
  description: string | null
  created_by: string
  start_at: string
  late_at: string | null
  end_at: string
  status: SessionStatus
}

export interface ListedSession extends AttendanceSession {
  my_record: AttendanceRecord | null
}

export interface AttendanceLeave {
  id: string
  user_id: string
  leave_date: string
  reason: string
  created_at: string
}

export interface Page<T> {
  items: T[]
  page: number
  page_size: number
  total: number
  total_pages: number
}

export interface DateRange {
  start_date: string
  end_date: string
}

interface CreateSession {
  title: string
  description: string
  start_at: string
  late_at: string | null
  end_at: string
  participant_user_ids?: string[]
}

interface Correction {
  status: Exclude<AttendanceStatus, 'PENDING'>
  check_in_at: string | null
  reason: string
}

const sessionPath = '/attendance-sessions'
const errorMessages: Partial<Record<string, string>> = {
  INVALID_DATE_RANGE: '查询日期范围无效。',
  INVALID_STATUS: '所选状态无效。',
  INVALID_ATTENDANCE_TIME: '时间不符合场次规则，请检查开始、迟到和截止时间。',
  SESSION_NOT_FOUND: '找不到该考勤场次。',
  NOT_PARTICIPANT: '你未被列入该场次的考勤名单。',
  SESSION_NOT_STARTED: '考勤尚未开始。',
  SESSION_CLOSED: '考勤已截止或提前结束。',
  SESSION_CANCELLED: '考勤已取消。',
  ATTENDANCE_ALREADY_RECORDED: '当前考勤结果不允许签到。',
  LEAVE_ALREADY_REQUESTED: '该日期已登记过不同理由的请假，请查看本人记录。',
  RECORD_NOT_FOUND: '找不到该考勤记录。',
  INVALID_STATE_TRANSITION: '场次或记录的当前状态不允许该操作。',
}

/** 优先展示考勤业务错误，通用错误沿用认证模块。 */
export function attendanceErrorMessage(error: unknown): string {
  return error instanceof ApiError && Object.hasOwn(errorMessages, error.code)
    ? errorMessages[error.code] ?? authErrorMessage(error)
    : authErrorMessage(error)
}

/** 考勤接口均返回实体或分页，缺少 data 时按无效响应处理。 */
async function attendanceRequest<T>(path: `/${string}`, token: string, options?: RequestInit): Promise<T> {
  const data = await request<T>(path, options, token)
  if (data == null) throw new ApiError('INVALID_RESPONSE', '考勤响应缺少数据')
  return data
}

/** 按场次开始日期和可选状态分页。 */
export function listSessions(token: string, dates: DateRange, page: number, signal: AbortSignal, status?: SessionStatus) {
  const query = new URLSearchParams({ ...dates, page: String(page) })
  if (status) query.set('status', status)
  return attendanceRequest<Page<ListedSession>>(`${sessionPath}?${query}`, token, { signal })
}

/** 让服务端对当前账号和时效判定签到结果。 */
export function checkIn(token: string, sessionId: string) {
  return attendanceRequest<AttendanceRecord>(`${sessionPath}/${encodeURIComponent(sessionId)}/check-in`, token, {
    method: 'POST',
  })
}

/** 按上海自然日登记本人请假。 */
export function registerLeave(token: string, leaveDate: string, reason: string) {
  return attendanceRequest<AttendanceLeave>('/attendance-leaves', token, {
    method: 'POST',
    body: JSON.stringify({ leave_date: leaveDate, reason }),
  })
}

/** 按日期读取本人场次记录，包含场次的取消标记。 */
export function listHistory(token: string, userId: string, dates: DateRange, page: number, signal: AbortSignal) {
  const query = new URLSearchParams({ ...dates, page: String(page) })
  return attendanceRequest<Page<AttendanceHistory>>(
    `/users/${encodeURIComponent(userId)}/attendance-records?${query}`, token, { signal },
  )
}

/** 读取本人按日登记及理由。 */
export function listLeaves(token: string, userId: string, dates: DateRange, page: number, signal: AbortSignal) {
  const query = new URLSearchParams({ ...dates, page: String(page) })
  return attendanceRequest<Page<AttendanceLeave>>(
    `/users/${encodeURIComponent(userId)}/attendance-leaves?${query}`, token, { signal },
  )
}

/** 创建场次，省略参加名单时由服务端确定全体有效队员。 */
export function createSession(token: string, input: CreateSession) {
  return attendanceRequest<AttendanceSession & { expected_count: number }>(sessionPath, token, {
    method: 'POST',
    body: JSON.stringify(input),
  })
}

/** 获取场次创建时确定的参与名单及考勤结果。 */
export function listSessionRecords(token: string, sessionId: string, page: number, signal: AbortSignal) {
  const query = new URLSearchParams({ page: String(page) })
  return attendanceRequest<Page<AttendanceRecord>>(
    `${sessionPath}/${encodeURIComponent(sessionId)}/records?${query}`, token, { signal },
  )
}

/** 按服务端状态机关闭或取消场次。 */
export function changeSessionState(token: string, sessionId: string, action: 'close' | 'cancel') {
  return attendanceRequest<AttendanceSession>(`${sessionPath}/${encodeURIComponent(sessionId)}/${action}`, token, {
    method: 'POST',
  })
}

/** 提交修正结果和审计必需的原因。 */
export function correctRecord(token: string, recordId: string, input: Correction) {
  return attendanceRequest<AttendanceRecord>(`/attendance-records/${encodeURIComponent(recordId)}`, token, {
    method: 'PATCH',
    body: JSON.stringify(input),
  })
}
