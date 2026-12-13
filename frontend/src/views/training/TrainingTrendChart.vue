<script setup lang="ts">
import { computed, shallowRef, useTemplateRef, watchEffect } from 'vue'
import TrainingDayDetail from './TrainingDayDetail.vue'
import { signed } from './presentation.ts'
import { drawTrend, lineStyle, pointAt, type TrendLine } from './trendChart.ts'

const props = defineProps<{ dates: string[]; lines: TrendLine[]; metric: 'AC' | 'Rating' }>()
const canvas = useTemplateRef('plot')
const pointerIndex = shallowRef<number>()
const keyboardIndex = shallowRef(0)
const keyboardActive = shallowRef(false)
const activeIndex = computed(() => pointerIndex.value ?? (keyboardActive.value ? keyboardIndex.value : undefined))
const activeDate = computed(() => props.dates[activeIndex.value ?? -1])
const hasValues = computed(() => props.lines.some(line => line.points.some(point => point.value !== null)))
const selected = computed(() => {
  const index = activeIndex.value
  if (index === undefined) return []
  return props.lines.map((line, colorIndex) => ({
    ...line,
    style: lineStyle(colorIndex),
    point: line.points[index],
  }))
})

watchEffect((onCleanup) => {
  const plot = canvas.value
  if (!plot) return
  const observer = new ResizeObserver(() => drawTrend(plot, props.dates, props.lines, activeIndex.value))
  observer.observe(plot)
  onCleanup(() => observer.disconnect())
}, { flush: 'post' })

watchEffect(() => {
  if (canvas.value) drawTrend(canvas.value, props.dates, props.lines, activeIndex.value)
}, { flush: 'post' })

function inspect(event: PointerEvent) {
  const bounds = canvas.value?.getBoundingClientRect()
  if (bounds) pointerIndex.value = pointAt(event.clientX - bounds.left, bounds.width, props.dates.length)
}
</script>

<template>
  <p v-if="!hasValues" class="hint">
    {{ metric === 'AC' ? '区间内暂无已知 AC。' : '区间内暂无可计算的 Rating 变化。' }}
  </p>
  <div class="plot-area">
    <canvas ref="plot" aria-hidden="true" @pointermove="inspect" @pointerdown="inspect"
      @pointerleave="pointerIndex = undefined" />
    <label class="date-browser">
      <span>{{ metric }} 日期浏览</span>
      <input v-model.number="keyboardIndex" type="range" min="0" :max="dates.length - 1"
        :aria-valuetext="dates[keyboardIndex]" @focus="keyboardActive = true"
        @blur="keyboardActive = false" @input="pointerIndex = undefined" />
    </label>
  </div>
  <ul class="legend" aria-label="图例">
    <li v-for="(line, index) in lines" :key="line.id">
      <span aria-hidden="true" class="legend-line" :style="{ color: lineStyle(index).color }"
        :data-dashed="lineStyle(index).dash.length > 0"></span> {{ line.label }}
    </li>
  </ul>
  <div v-if="activeDate" class="point-detail" role="status">
    <strong>{{ activeDate }}</strong>
    <ul>
      <li v-for="entry in selected" :key="entry.id">
        <span aria-hidden="true" class="legend-line" :style="{ color: entry.style.color }"
          :data-dashed="entry.style.dash.length > 0"></span> <strong>{{ entry.label }}</strong>
        <div v-if="entry.point?.day" class="point-values"><TrainingDayDetail :day="entry.point.day" /></div>
        <span v-else-if="metric === 'Rating'" class="point-values">
          变化 {{ entry.point?.value == null ? '未知' : signed(entry.point.value) }}
          <span v-if="entry.point?.rating != null"> · Rating {{ entry.point.rating }}</span>
        </span>
        <span v-else class="point-values">AC 未知</span>
      </li>
    </ul>
  </div>
</template>

<style scoped>
.plot-area { border: 1px solid var(--line); border-radius: var(--radius-control); }
canvas { display: block; width: 100%; height: 12rem; }
.date-browser {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.45rem;
  padding: 0.15rem 0.75rem 0.5rem;
  font-size: 0.85rem;
}
.date-browser input { flex: 1 1 8rem; min-width: 0; }
.legend, .point-detail ul { list-style: none; padding: 0; margin: 0.5rem 0; }
.legend {
  display: flex;
  flex-wrap: wrap;
  gap: 0.25rem 0.75rem;
  max-height: 5rem;
  overflow: auto;
  font-size: 0.875rem;
}
.legend-line { display: inline-block; width: 20px; border-top: 2px solid; vertical-align: middle; }
.legend-line[data-dashed="true"] { border-top-style: dashed; }
.point-detail {
  font-size: 0.875rem;
  padding: 0.55rem 0.75rem;
  border-radius: var(--radius-control);
  background: var(--canvas);
  overflow-wrap: anywhere;
}
.point-detail ul { columns: 2 13rem; }
.point-detail li { break-inside: avoid; margin-bottom: 0.5rem; }
.point-values { display: block; padding-left: 0.95rem; }
</style>
