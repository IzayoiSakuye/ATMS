import type { TrainingDay } from '../../api/training.ts'

export interface TrendPoint {
  value: number | null
  day?: TrainingDay
  rating?: number | null
}

export interface TrendLine {
  id: string
  label: string
  points: TrendPoint[]
}

export interface TrendLineStyle {
  color: string
  dash: number[]
}

export interface StyledTrendLine extends TrendLine {
  style: TrendLineStyle
}

const lineDashes = [
  [],
  [10, 5],
  [2, 5],
  [12, 4, 2, 4],
  [5, 7],
  [9, 4, 2, 4, 2, 4],
  [3, 3, 3, 8],
  [16, 4, 6, 4],
]

export function lineStyle(index: number): TrendLineStyle {
  // 全队查询没有人数上限。预设用尽后将序号编码为不同的短划组合。
  const dash = lineDashes[index] ?? [3, 4, ...Array.from(index.toString(3), digit => [4 + 4 * Number(digit), 4]).flat()]
  return {
    color: index === 0 ? '#0071e3' : index % 2 === 1 ? '#1d1d1f' : '#65656b',
    dash,
  }
}

export function setTrendStroke(context: CanvasRenderingContext2D, { color, dash }: TrendLineStyle) {
  context.strokeStyle = color
  context.lineWidth = 2
  context.setLineDash(dash)
}

const padding = { left: 56, right: 18, top: 13, bottom: 29 }

function plotWidth(width: number) {
  return width - padding.left - padding.right
}

export function pointAt(x: number, width: number, count: number) {
  const position = (x - padding.left) / Math.max(1, plotWidth(width))
  return Math.max(0, Math.min(count - 1, Math.round(position * (count - 1))))
}

export function drawTrend(
  canvas: HTMLCanvasElement, dates: string[], lines: StyledTrendLine[], active: number | undefined, highlightedId: string | undefined,
) {
  const width = canvas.clientWidth
  const height = canvas.clientHeight
  const context = canvas.getContext('2d')
  if (!context || width <= padding.left + padding.right || dates.length === 0) return

  const ratio = window.devicePixelRatio || 1
  canvas.width = Math.round(width * ratio)
  canvas.height = Math.round(height * ratio)
  context.scale(ratio, ratio)

  let minimum = 0
  let maximum = 0
  for (const line of lines) {
    for (const { value } of line.points) {
      if (value === null) continue
      minimum = Math.min(minimum, value)
      maximum = Math.max(maximum, value)
    }
  }

  const step = Math.max(1, Math.ceil((maximum - minimum) / 4))
  minimum = Math.floor(minimum / step) * step
  maximum = Math.max(step, Math.ceil(maximum / step) * step)
  const bottom = height - padding.bottom
  const x = (index: number) => padding.left + plotWidth(width) *
    (dates.length === 1 ? 0.5 : index / (dates.length - 1))
  const y = (value: number) => bottom - (value - minimum) / (maximum - minimum) * (bottom - padding.top)

  context.font = '11px system-ui'
  context.fillStyle = '#59595f'
  context.textAlign = 'right'
  context.textBaseline = 'middle'
  for (let label = minimum; label <= maximum; label += step) {
    const rowY = y(label)
    context.strokeStyle = label === 0 ? '#929297' : '#dedee3'
    context.beginPath()
    context.moveTo(padding.left, rowY)
    context.lineTo(width - padding.right, rowY)
    context.stroke()
    context.fillText(new Intl.NumberFormat('zh-CN', { notation: 'compact' }).format(label), padding.left - 5, rowY)
  }

  const labelCount = Math.min(dates.length, Math.max(2, Math.floor(plotWidth(width) / 45)))
  context.textAlign = 'center'
  for (let i = 0; i < labelCount; i++) {
    const index = labelCount === 1 ? 0 : Math.round(i * (dates.length - 1) / (labelCount - 1))
    context.fillText(dates[index]?.slice(5) ?? '', x(index), bottom + 14)
  }

  if (active !== undefined) {
    context.strokeStyle = '#59595f'
    context.beginPath()
    context.moveTo(x(active), padding.top)
    context.lineTo(x(active), bottom)
    context.stroke()
  }

  const highlighted = lines.find(line => line.id === highlightedId)
  const ordered = highlighted ? [...lines.filter(line => line !== highlighted), highlighted] : lines
  ordered.forEach(line => {
    context.globalAlpha = highlighted && line !== highlighted ? 0.22 : 1
    setTrendStroke(context, line.style)
    context.fillStyle = line.style.color
    context.beginPath()
    let connected = false
    line.points.forEach(({ value }, index) => {
      if (value === null) {
        connected = false
        return
      }
      if (connected) context.lineTo(x(index), y(value))
      else context.moveTo(x(index), y(value))
      connected = true
    })
    context.stroke()

    line.points.forEach(({ value }, index) => {
      if (value === null) return
      context.beginPath()
      context.arc(x(index), y(value), index === active ? 4 : 2.5, 0, 2 * Math.PI)
      context.fill()
    })
  })
}
