import type { TrainingDates } from '../../api/training.ts'
import { dayRange } from '../attendance/dates.ts'
import { maxReportDate, validReportDate } from '../oj/reportInputs.ts'

export function offsetDay(day: string, offset: number) {
  const date = new Date(`${day}T00:00:00Z`)
  date.setUTCDate(date.getUTCDate() + offset)
  return date.toISOString().slice(0, 10)
}

// 后端的排除结束日也必须能用四位年份表示。
export const latestIncludedDay = offsetDay(maxReportDate, -1)

export function inclusiveDates(start: string, end: string): TrainingDates | undefined {
  if (!validReportDate(start) || !validReportDate(end) || start > end ||
    end > latestIncludedDay || Date.parse(end) - Date.parse(start) > 365 * 86_400_000) return
  return { start_date: start, end_date: dayRange(end).end_date }
}

export function datesInRange({ start_date, end_date }: TrainingDates) {
  const dates: string[] = []
  for (let day = start_date; day < end_date; day = offsetDay(day, 1)) dates.push(day)
  return dates
}
