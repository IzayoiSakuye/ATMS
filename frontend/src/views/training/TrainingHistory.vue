<script setup lang="ts">
import type { TrainingOverview } from '../../api/training.ts'
import TrainingHeatmap from './TrainingHeatmap.vue'

defineProps<{ overview: TrainingOverview }>()
</script>

<template>
  <dl class="totals">
    <div><dt>总提交数</dt><dd>{{ overview.totals.total_submissions ?? '—' }}</dd></div>
    <div><dt>总 AC</dt><dd>{{ overview.totals.total_daily_solved ?? '—' }}</dd></div>
  </dl>
  <p v-if="overview.totals.recorded_days === 0" class="hint">暂无已知日报。</p>
  <p v-else class="hint">
    合计来自已知日报，已记录 {{ overview.totals.recorded_days }} 天，其中 AC 覆盖完整
    {{ overview.totals.covered_days }} 天。同题跨日通过按日计数。
  </p>
  <h3>最近 12 周每日 AC</h3>
  <TrainingHeatmap :days="overview.daily" />
</template>

<style scoped>
.totals { display: flex; flex-wrap: wrap; gap: 0.75rem; }
.totals div { min-width: 8rem; padding: 16px; background: var(--canvas); border-radius: var(--radius-control); }
.totals dd { margin: 0.2rem 0 0; font-size: 1.5rem; font-weight: 650; }
</style>
