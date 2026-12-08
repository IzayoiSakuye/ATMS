const shanghai = { timeZone: 'Asia/Shanghai' }
const date = new Intl.DateTimeFormat('sv-SE', {
  ...shanghai, year: 'numeric', month: '2-digit', day: '2-digit',
})
const datetime = new Intl.DateTimeFormat('sv-SE', {
  ...shanghai, year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit',
})

/** 按上海日期初始化筛选，独立于浏览器所在时区。 */
export function shanghaiDate(instant = new Date()) {
  return date.format(instant)
}

/** 用 UTC 做日历加法，得到上海自然日的左闭右开日期区间。 */
export function dayRange(day: string) {
  const next = new Date(`${day}T00:00:00Z`)
  next.setUTCDate(next.getUTCDate() + 1)
  return { start_date: day, end_date: next.toISOString().slice(0, 10) }
}

/** 显示上海时间，也可用来回填 datetime-local 控件。 */
export function displayTime(iso: string) {
  return datetime.format(new Date(iso))
}

/** 将控件里的墙上时间作为上海时间提交。 */
export function shanghaiTimestamp(local: string) {
  return `${local.length === 16 ? `${local}:00` : local}+08:00`
}
