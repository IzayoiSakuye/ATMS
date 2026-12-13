import { reportPlatforms } from '../../api/ojReports.ts'
import type { TrainingDay } from '../../api/training.ts'

export function solvedLabel(day: TrainingDay) {
  if (day.daily_solved === null) return '—（缺数据）'
  return day.solved_complete ? String(day.daily_solved) : `${day.daily_solved}（已知部分）`
}

export function platformSolved(day: TrainingDay) {
  return day.platforms.map(platform => {
    const count = platform.daily_solved ?? '—'
    const partial = platform.daily_solved !== null && platform.coverage === 'PARTIAL' ? '（部分覆盖）' : ''
    return `${reportPlatforms[platform.platform]} ${count}${partial}`
  }).join('、')
}

export function signed(value: number | null) {
  return value === null ? '—' : value > 0 ? `+${value}` : String(value)
}
