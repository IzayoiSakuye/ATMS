import type { TrainingWeeklyReport, WeeklyActivity } from '../../api/training.ts'

type CsvCell = string | number | null

function csvCell(value: CsvCell) {
  if (typeof value !== 'string') return value ?? ''
  // 引号处理 CSV 分隔符，前置单引号防止表格软件把文本当成公式。
  const safe = /^[\t\r\n]|^[\s\p{Cf}]*[=+\-@＝＋－＠]/u.test(value) ? `'${value}` : value
  return `"${safe.replaceAll('"', '""')}"`
}

function activityCells({ submissions, daily_solved, coverage }: WeeklyActivity) {
  return [
    submissions, daily_solved, coverage.recorded_slots, coverage.expected_slots,
    coverage.complete_slots, coverage.partial_slots, coverage.missing_slots,
  ]
}

export function downloadWeeklyReportCsv(report: TrainingWeeklyReport) {
  const period = [report.week_start, report.week_end, report.time_zone]
  const rows: CsvCell[][] = [
    [
      '类型', '周起始日（含）', '周结束日（含）', '时区', '日期／队员', '提交数', '逐日 AC 合计',
      '已覆盖成员日', '应覆盖成员日', '完整成员日', '部分成员日', '缺失成员日',
      '在队人数', '有已知日报人数', '统计口径', '摘要',
    ],
    [
      '全队汇总', ...period, '全队', ...activityCells(report.totals),
      report.team_size, report.members_with_reports, report.metric_description, report.summary,
    ],
    ...report.daily.map(day => [
      '每日', ...period, day.statistic_date, ...activityCells(day.totals), null, null, null, null,
    ]),
    ...report.members.map(member => [
      '成员', ...period, member.nickname, ...activityCells(member.totals), null, null, null, null,
    ]),
  ]
  const csv = rows.map(row => row.map(csvCell).join(',')).join('\r\n')
  const url = URL.createObjectURL(new Blob(['\uFEFF', csv, '\r\n'], { type: 'text/csv;charset=utf-8' }))
  const link = document.createElement('a')
  link.href = url
  link.download = `训练周报-${report.week_start}.csv`
  link.click()
  setTimeout(() => URL.revokeObjectURL(url), 0)
}
