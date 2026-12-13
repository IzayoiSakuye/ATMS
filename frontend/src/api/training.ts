import type { ReportPlatform } from './ojReports.ts'
import { codeforcesPlatform, ojRequest } from './oj.ts'

type Coverage = 'COMPLETE' | 'PARTIAL' | 'MISSING'

export interface TrainingDates {
  start_date: string
  end_date: string
}

export interface TrainingDay {
  statistic_date: string
  daily_submissions: number | null
  daily_solved: number | null
  coverage: Coverage
  solved_complete: boolean
  platforms: {
    platform: ReportPlatform
    daily_submissions: number | null
    daily_solved: number | null
    coverage: Coverage
  }[]
}

export interface RecentContest {
  platform: ReportPlatform
  contest_name: string
  contest_date: string
  contest_url: string | null
  solved_count: number | null
  total_problems: number | null
  upsolved_count: number | null
  pending_count: number | null
  contest_rank: number | null
  rating_change: number | null
  upsolved_covered_until: string | null
}

interface Member {
  user_id: string
  nickname: string
}

export interface WeeklyActivity {
  submissions: number | null
  daily_solved: number | null
  coverage: {
    recorded_slots: number
    expected_slots: number
    complete_slots: number
    partial_slots: number
    missing_slots: number
  }
}

export interface TrainingWeeklyReport {
  week_start: string
  week_end: string
  time_zone: string
  team_size: number
  members_with_reports: number
  totals: WeeklyActivity
  daily: { statistic_date: string; totals: WeeklyActivity }[]
  members: (Member & { totals: WeeklyActivity })[]
  metric_description: string
  summary: string
}

export interface TrainingOverview extends TrainingDates, Member {
  totals: {
    total_submissions: number | null
    total_daily_solved: number | null
    recorded_days: number
    covered_days: number
  }
  today: TrainingDay
  daily: TrainingDay[]
  recent_contests: RecentContest[]
}

interface RankingPage<Item> {
  items: Item[]
  page: number
  page_size: number
  total: number
  total_pages: number
}

type Rankings = TrainingDates & RankingPage<Member & {
  daily_solved: number | null
  covered_days: number
  expected_days: number
  data_complete: boolean
  rank: number | null
}>

export type PlatformRankingMetric = 'RATING' | 'RATING_CHANGE' | 'SOLVED_CHANGE'

interface PlatformRankingsQuery {
  dates: TrainingDates
  metric: PlatformRankingMetric
  page: number
}

type PlatformRankings = RankingPage<Member & {
  account_id: string | null
  rating: number | null
  rating_change: number | null
  solved_change: number | null
  rank: number | null
  data_complete: boolean
}>

interface Trends extends TrainingDates {
  platform: ReportPlatform
  members: (Member & {
    daily: TrainingDay[]
    rating_before: number | null
    rating_trend: {
      statistic_date: string
      rating: number | null
      rating_change: number | null
    }[]
  })[]
}

export function getTrainingOverview(token: string, signal: AbortSignal, userId: string) {
  return ojRequest<TrainingOverview>(
    `/analytics/training/users/${encodeURIComponent(userId)}/overview`, token, { signal },
  )
}

export function getTrainingWeeklyReport(token: string, signal: AbortSignal, weekStart: string) {
  const query = weekStart ? `?${new URLSearchParams({ week_start: weekStart })}` : ''
  return ojRequest<TrainingWeeklyReport>(`/analytics/training/weekly-report${query}`, token, { signal })
}

export function getTrainingRankings(token: string, signal: AbortSignal, dates: TrainingDates, page: number) {
  const query = new URLSearchParams({ ...dates, page: String(page) })
  return ojRequest<Rankings>(`/analytics/training/rankings?${query}`, token, { signal })
}

export function getPlatformRankings(token: string, signal: AbortSignal, { dates, metric, page }: PlatformRankingsQuery) {
  const query = new URLSearchParams({ ...dates, platform: codeforcesPlatform, metric, page: String(page) })
  return ojRequest<PlatformRankings>(`/analytics/rankings?${query}`, token, { signal })
}

export function getTrainingTrends(
  token: string, signal: AbortSignal, dates: TrainingDates, platform: ReportPlatform, memberIds: string[],
) {
  const query = new URLSearchParams({ ...dates, platform })
  for (const id of memberIds) query.append('user_id', id)
  return ojRequest<Trends>(`/analytics/training/trends?${query}`, token, { signal })
}
