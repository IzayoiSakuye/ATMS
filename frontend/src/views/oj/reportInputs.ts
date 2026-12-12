export const minReportDate = '1000-01-01'
export const maxReportDate = '9999-12-31'
export const maxCount = 2_147_483_647
export const minRating = -2_147_483_648

export function validReportDate(date: string) {
  return /^\d{4}-\d{2}-\d{2}$/.test(date) && date >= minReportDate && date <= maxReportDate
}

export function validReportUsername(username: string) {
  return username.length > 0 && [...username].length <= 128 && !/[\s\p{Control}:;\/\\]/u.test(username)
}

export function validInteger(value: number | string, min = 0): value is number {
  return typeof value === 'number' && Number.isInteger(value) && value >= min && value <= maxCount
}

export function safeContestUrl(value: string | null) {
  if (!value || !/^https?:\/\//i.test(value) || /[\s\p{Control}\\]/u.test(value)) return null
  try {
    const url = new URL(value)
    return url.hostname && !url.username && !url.password ? value : null
  } catch {
    return null
  }
}
