<script setup lang="ts">
import { computed, shallowRef } from 'vue'
import { ojErrorMessage } from '../../api/oj.ts'
import { ApiError } from '../../api/request.ts'
import { getPlatformRankings, type PlatformRankingMetric } from '../../api/training.ts'
import { shanghaiDate } from '../attendance/dates.ts'
import { minReportDate } from '../oj/reportInputs.ts'
import { signed } from './presentation.ts'
import { inclusiveDates, latestIncludedDay, offsetDay } from './ranges.ts'
import { useTrainingRequest } from './useTrainingRequest.ts'

const metricLabels: Record<PlatformRankingMetric, string> = {
  RATING: '期末 Rating',
  RATING_CHANGE: 'Rating 变化',
  SOLVED_CHANGE: '区间过题数',
}
const rangeMessage = '请选择有效的日期，结束日须不早于开始日，区间最多 366 天。'
const today = shanghaiDate()
const start = shallowRef(offsetDay(today, -7))
const end = shallowRef(offsetDay(today, -1))
const filterError = shallowRef('')
const query = shallowRef({
  dates: { start_date: start.value, end_date: today },
  metric: 'RATING' as PlatformRankingMetric,
  page: 1,
})

const { data, loading, error, reload } = useTrainingRequest(query, getPlatformRankings, failure =>
  failure instanceof ApiError && failure.code === 'INVALID_DATE_RANGE' ? rangeMessage : ojErrorMessage(failure),
)

const metric = computed({
  get: () => query.value.metric,
  set: (value: PlatformRankingMetric) => {
    query.value = { ...query.value, metric: value, page: 1 }
  },
})
const appliedEnd = computed(() => offsetDay(query.value.dates.end_date, -1))
const canGoBack = computed(() => !loading.value && query.value.page > 1)
const canGoNext = computed(() => !!data.value && data.value.page < data.value.total_pages)

function applyDates() {
  const dates = inclusiveDates(start.value, end.value)
  if (!dates) {
    filterError.value = rangeMessage
    return
  }
  filterError.value = ''
  query.value = { ...query.value, dates, page: 1 }
}

function goToPage(direction: -1 | 1) {
  if (direction === -1 ? !canGoBack.value : !canGoNext.value) return
  query.value = { ...query.value, page: query.value.page + direction }
}
</script>

<template>
  <section aria-labelledby="platform-ranking-heading">
    <h3 id="platform-ranking-heading">Codeforces 同平台对比</h3>
    <form class="filters" @submit.prevent="applyDates" @input="filterError = ''">
      <label class="field">开始日
        <input v-model="start" type="date" :min="minReportDate" :max="latestIncludedDay" required />
      </label>
      <label class="field">结束日（含）
        <input v-model="end" type="date" :min="start || minReportDate" :max="latestIncludedDay" required />
      </label>
      <button type="submit">查询区间</button>
    </form>
    <p v-if="filterError" class="error" role="alert">{{ filterError }}</p>
    <div class="filters">
      <label class="field">排序指标（降序）
        <select v-model="metric">
          <option v-for="(label, value) in metricLabels" :key="value" :value="value">{{ label }}</option>
        </select>
      </label>
    </div>
    <p class="hint">{{ query.dates.start_date }} 至 {{ appliedEnd }}（上海时间）</p>
    <p v-if="loading" role="status">正在读取 Codeforces 排行…</p>
    <div v-else-if="error">
      <p class="error" role="alert">{{ error }}</p>
      <button type="button" @click="reload">重试 Codeforces 排行</button>
    </div>
    <template v-else-if="data">
      <p v-if="data.items.length === 0" class="hint" role="status">当前页暂无队员。</p>
      <template v-else>
        <div class="table-scroll" role="region" aria-label="Codeforces 成员排名" tabindex="0">
          <table class="ranking-table" aria-describedby="platform-ranking-rules">
            <thead>
              <tr>
                <th scope="col">名次</th>
                <th scope="col">队员</th>
                <th scope="col" :aria-sort="metric === 'RATING' ? 'descending' : undefined">{{ metricLabels.RATING }}</th>
                <th scope="col" :aria-sort="metric === 'RATING_CHANGE' ? 'descending' : undefined">{{ metricLabels.RATING_CHANGE }}</th>
                <th scope="col" :aria-sort="metric === 'SOLVED_CHANGE' ? 'descending' : undefined">{{ metricLabels.SOLVED_CHANGE }}</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in data.items" :key="row.user_id">
                <td>{{ row.rank ?? '无名次' }}</td>
                <th scope="row">
                  {{ row.nickname }}
                  <span v-if="row.account_id === null" class="hint binding-status">当前未绑定</span>
                </th>
                <td>{{ row.rating ?? '期末 Rating 暂不可确认' }}</td>
                <td>{{ row.rating_change === null ? '基准缺失或区间不可比较' : signed(row.rating_change) }}</td>
                <td>{{ row.solved_change ?? (row.data_complete ? '过题数暂不可确认' : '提交覆盖不足或过题数无法确认') }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p id="platform-ranking-rules" class="hint">区间过题按题目去重。同分并列，所选指标未知的队员列在末尾。</p>
      </template>
    </template>
    <nav class="actions" aria-label="Codeforces 排行分页">
      <button type="button" :aria-disabled="!canGoBack" @click="goToPage(-1)">上一页</button>
      <span aria-live="polite">
        <template v-if="data?.total_pages">第 {{ data.page }} / {{ data.total_pages }} 页 · 共 {{ data.total }} 人</template>
      </span>
      <button type="button" :aria-disabled="!canGoNext" @click="goToPage(1)">下一页</button>
    </nav>
  </section>
</template>

<style scoped>
@import './filters.css';

.table-scroll { overflow-x: auto; }
.ranking-table { width: 100%; min-width: 38rem; border-collapse: collapse; text-align: left; }
.ranking-table :is(th, td) { padding: 0.55rem 0.4rem; border-bottom: 1px solid var(--line); }
.ranking-table th[scope="row"] { font-weight: normal; overflow-wrap: anywhere; }
.binding-status { display: block; }
.actions button[aria-disabled="true"] { opacity: 0.6; cursor: default; }
</style>
