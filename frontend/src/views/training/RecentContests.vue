<script setup lang="ts">
import { computed } from 'vue'
import { reportPlatforms } from '../../api/ojReports.ts'
import type { RecentContest } from '../../api/training.ts'
import { displayTime } from '../attendance/dates.ts'
import { safeContestUrl } from '../oj/reportInputs.ts'
import { signed } from './presentation.ts'

const props = defineProps<{ contests: RecentContest[] }>()
const rows = computed(() => props.contests.slice(0, 3).map(contest => ({
  ...contest,
  safeUrl: safeContestUrl(contest.contest_url),
})))
</script>

<template>
  <p v-if="rows.length === 0" class="hint">暂无近期比赛。</p>
  <ul v-else class="contests">
    <li v-for="(contest, index) in rows" :key="index">
      <h3>
        <a v-if="contest.safeUrl" :href="contest.safeUrl" target="_blank" rel="noopener noreferrer">{{ contest.contest_name }}</a>
        <span v-else>{{ contest.contest_name }}</span>
      </h3>
      <p class="hint">{{ contest.contest_date }} · {{ reportPlatforms[contest.platform] }}</p>
      <dl class="contest-metrics">
        <div><dt>赛中 AC</dt><dd>{{ contest.solved_count ?? '—' }}</dd></div>
        <div><dt>待补题</dt><dd>{{ contest.pending_count ?? '—' }}</dd></div>
        <div><dt>排名</dt><dd>{{ contest.contest_rank ?? '—' }}</dd></div>
        <div><dt>Rating 变化</dt><dd>{{ signed(contest.rating_change) }}</dd></div>
      </dl>
      <details v-if="contest.upsolved_covered_until">
        <summary>补题覆盖</summary>
        <p class="hint">已统计至 {{ displayTime(contest.upsolved_covered_until) }}（上海时间）</p>
      </details>
    </li>
  </ul>
</template>

<style scoped>
.contests { list-style: none; display: grid; gap: 0.65rem; padding: 0; }
.contests li { padding: 0.8rem; border: 1px solid var(--line); border-radius: var(--radius-control); overflow-wrap: anywhere; }
.contests h3 { margin: 0; font-size: 1.05rem; }
.contest-metrics { display: flex; flex-wrap: wrap; gap: 0.65rem 1.25rem; margin: 0.75rem 0; }
.contest-metrics dt { color: var(--muted); font-size: 0.875rem; }
.contest-metrics dd { margin: 0.2rem 0 0; font-weight: 650; }
</style>
