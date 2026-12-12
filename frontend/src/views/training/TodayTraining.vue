<script setup lang="ts">
import type { TrainingDay } from '../../api/training.ts'
import { platformSolved, solvedLabel } from './presentation.ts'
import TrainingDayDetail from './TrainingDayDetail.vue'

defineProps<{ day: TrainingDay }>()
</script>

<template>
  <p class="hint">{{ day.statistic_date }}（上海时间）</p>
  <dl class="metrics">
    <div>
      <dt>提交数</dt>
      <dd>{{ day.daily_submissions ?? '—' }}</dd>
      <small v-if="day.daily_submissions !== null && day.coverage === 'PARTIAL'">部分覆盖</small>
    </div>
    <div class="solved">
      <dt>过题数（AC）</dt>
      <dd tabindex="0" :aria-label="`AC ${solvedLabel(day)}，${platformSolved(day) || '暂无 OJ 明细'}`">
        {{ day.daily_solved ?? '—' }}
      </dd>
      <small v-if="day.daily_solved !== null && !day.solved_complete">已知部分</small>
      <div class="day-detail" aria-hidden="true"><TrainingDayDetail :day="day" /></div>
    </div>
  </dl>
  <p v-if="day.coverage === 'MISSING'" class="hint">今天暂无训练数据。</p>
</template>

<style scoped>
.metrics { display: flex; flex-wrap: wrap; gap: 0.75rem; }
.metrics > div { min-width: 8rem; padding: 0.65rem 1rem; background: #f2f5fa; border-radius: 0.5rem; }
.metrics dd { margin: 0.2rem 0 0; font-size: 1.5rem; font-weight: 650; }
.solved { position: relative; }
.solved dd:focus-visible { outline: 2px solid #2456b2; outline-offset: 3px; }
.day-detail {
  display: none;
  position: absolute;
  z-index: 1;
  inset: 100% auto auto 0;
  width: max-content;
  max-width: min(16rem, calc(100vw - 4rem));
  padding: 0.55rem;
  border-radius: 0.4rem;
  border: 1px solid #c4d4df;
  background: #fff;
  font-size: 0.875rem;
}
.solved:hover .day-detail, .solved:focus-within .day-detail { display: block; }
@media (max-width: 30rem) { .day-detail { position: static; width: auto; } }
</style>
