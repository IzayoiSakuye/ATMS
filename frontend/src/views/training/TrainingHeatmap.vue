<script setup lang="ts">
import { computed, shallowRef } from 'vue'
import type { TrainingDay } from '../../api/training.ts'
import { platformSolved, solvedLabel } from './presentation.ts'
import TrainingDayDetail from './TrainingDayDetail.vue'

const props = defineProps<{ days: TrainingDay[] }>()
const focused = shallowRef<TrainingDay>()
const hovered = shallowRef<TrainingDay>()
const active = computed(() => hovered.value ?? focused.value)
const peak = computed(() => Math.max(1, ...props.days.map(day => day.daily_solved ?? 0)))
const cells = computed(() => props.days.map(day => ({
  day,
  level: day.daily_solved === null ? 'missing' :
    day.daily_solved === 0 ? 'zero' : Math.ceil(day.daily_solved / peak.value * 4),
  label: `${day.statistic_date}，AC ${solvedLabel(day)}，${platformSolved(day) || '暂无 OJ 明细'}`,
})))
const firstRow = computed(() => {
  const first = props.days[0]
  return first ? (new Date(`${first.statistic_date}T00:00:00Z`).getUTCDay() + 6) % 7 + 1 : 1
})
</script>

<template>
  <div v-if="cells.length" class="heatmap">
    <div class="calendar-scroll">
      <div class="calendar" role="group" aria-label="每日 AC 热力图">
        <div v-for="(cell, index) in cells" :key="cell.day.statistic_date"
          class="cell" tabindex="0" role="img" :aria-label="cell.label"
          :data-level="cell.level"
          :class="{ partial: cell.day.daily_solved !== null && !cell.day.solved_complete }"
          :style="index === 0 ? { gridRowStart: firstRow } : undefined"
          @mouseenter="hovered = cell.day" @mouseleave="hovered = undefined"
          @focus="focused = cell.day" @blur="focused = undefined">
        </div>
      </div>
    </div>
    <p class="range hint">{{ days[0]?.statistic_date }} 至 {{ days.at(-1)?.statistic_date }}（上海时间）</p>
    <div class="legend hint">
      <span><i class="cell" data-level="missing"></i> 缺数据</span>
      <span><i class="cell" data-level="zero"></i> 已知为 0</span>
      <span><i class="cell" data-level="1"></i><i class="cell" data-level="4"></i> AC 由少到多</span>
      <span><i class="cell partial" data-level="1"></i> 仅已知部分</span>
    </div>
    <div class="day-detail">
      <TrainingDayDetail v-if="active" :day="active" />
    </div>
  </div>
  <p v-else class="hint">暂无每日记录。</p>
</template>

<style scoped>
.calendar-scroll { overflow-x: auto; padding: 0.25rem; }
.calendar {
  display: grid;
  grid-template-rows: repeat(7, 1.1rem);
  grid-auto-columns: 1.1rem;
  grid-auto-flow: column;
  gap: 0.25rem;
  width: max-content;
}
.cell {
  position: relative;
  box-sizing: border-box;
  border-radius: 0.2rem;
  border: 1px solid var(--control-border);
  background: var(--surface);
}
.cell:focus-visible { outline: 2px solid var(--accent); outline-offset: 1px; }
.cell[data-level="missing"] {
  border-color: transparent;
  background: #e4e4e8;
}
.cell[data-level="missing"]::after {
  position: absolute;
  inset: 25%;
  border-bottom: 1px solid #59595f;
  transform: translateY(-25%) rotate(-45deg);
  content: '';
}
.cell[data-level="1"] { background: #acd3ff; }
.cell[data-level="2"] { background: #92c7ff; }
.cell[data-level="3"] { background: #4b9bea; }
.cell[data-level="4"] { background: #0071e3; }
.cell[data-level]:not([data-level="missing"], [data-level="zero"]) { border-color: var(--accent-text); }
.cell.partial::before {
  position: absolute;
  inset: 2px;
  border: 1px dashed var(--ink);
  border-radius: 1px;
  content: '';
}
.legend { display: flex; flex-wrap: wrap; gap: 0.35rem 1rem; }
.legend span { display: inline-flex; align-items: center; gap: 0.25rem; }
.legend i { display: inline-block; width: 0.9rem; height: 0.9rem; }
.day-detail { min-height: 3.2rem; margin-top: 0.5rem; font-size: 0.9rem; }
</style>
