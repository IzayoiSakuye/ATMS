import type { AttendanceStatus, SessionStatus } from '../../api/attendance.ts'

export const sessionLabels: Record<SessionStatus, string> = {
  SCHEDULED: '未开始',
  ACTIVE: '进行中',
  CLOSED: '已结束',
  CANCELLED: '已取消',
}

export const recordLabels: Record<AttendanceStatus, string> = {
  PENDING: '待签到',
  PRESENT: '正常出勤',
  LATE: '迟到',
  ABSENT: '缺勤',
  LEAVE: '请假',
}
