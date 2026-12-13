<script setup lang="ts">
import { computed, shallowRef, useTemplateRef, watchEffect } from 'vue'
import TrainingDayDetail from './TrainingDayDetail.vue'
import TrendLineSample from './TrendLineSample.vue'
import { signed } from './presentation.ts'
import { drawTrend, lineStyle, pointAt, type TrendLine } from './trendChart.ts'

const props = defineProps<{ dates: string[]; lines: TrendLine[]; metric: 'AC' | 'Rating' }>()
const canvas = useTemplateRef('plot')
const pointerIndex = shallowRef<number>()
const keyboardIndex = shallowRef(0)
const keyboardActive = shallowRef(false)
const highlightedId = shallowRef<string>()
const styledLines = computed(() => props.lines.map((line, index) => ({
  ...line,
  style: lineStyle(index),
  hasValues: line.points.some(point => point.value !== null),
})))
const activeIndex = computed(() => pointerIndex.value ?? (keyboardActive.value ? keyboardIndex.value : undefined))
const activeDate = computed(() => props.dates[activeIndex.value ?? -1])
const hasValues = computed(() => styledLines.value.some(line => line.hasValues))
const selected = computed(() => {
  const index = activeIndex.value
  if (index === undefined) return []
  return styledLines.value.map(line => ({
    ...line,
    point: line.points[index],
  }))
})

watchEffect((onCleanup) => {
  const plot = canvas.value
  if (!plot) return
  const observer = new ResizeObserver(() => drawTrend(plot, props.dates, styledLines.value, activeIndex.value, highlightedId.value))
  observer.observe(plot)
  onCleanup(() => observer.disconnect())
}, { flush: 'post' })

watchEffect(() => {
  if (canvas.value) drawTrend(canvas.value, props.dates, styledLines.value, activeIndex.value, highlightedId.value)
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
  <ul class="legend" :aria-label="metric + ' 图例'">
    <li v-for="line in styledLines" :key="line.id">
      <button class="legend-button" type="button" :disabled="!line.hasValues"
        :aria-pressed="highlightedId === line.id"
        @click="highlightedId = highlightedId === line.id ? undefined : line.id">
        <TrendLineSample :line-style="line.style" />
        {{ line.label }}
      </button>
    </li>
  </ul>
  <div v-if="activeDate" class="point-detail" role="status">
    <strong>{{ activeDate }}</strong>
    <ul>
      <li v-for="entry in selected" :key="entry.id">
        <div class="point-member"><TrendLineSample :line-style="entry.style" /> <strong>{{ entry.label }}</strong></div>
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
.plot-area canvas { display: block; width: 100%; height: 12rem; }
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
  max-height: 9rem;
  padding: 4px;
  overflow: auto;
  font-size: 0.875rem;
}
.legend li { max-width: 100%; }
.legend-button {
  gap: 8px;
  min-height: 32px;
  padding: 4px 8px;
  text-align: start;
}
.legend-button[aria-pressed="true"] { border-color: var(--accent); color: var(--accent-text); }
.legend-button:disabled { opacity: 1; color: var(--muted); }
.point-member { display: flex; align-items: center; gap: 8px; }

@media (max-width: 40rem) {
  .legend { max-height: 15rem; }
  .legend-button { min-height: 44px; }
}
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
