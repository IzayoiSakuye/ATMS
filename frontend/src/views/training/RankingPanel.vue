<script setup lang="ts">
import { shallowRef } from 'vue'
import { RouterLink } from 'vue-router'
import { getTrainingRankings } from '../../api/training.ts'
import { useAuthSession } from '../../composables/useAuthSession.ts'
import { shanghaiDate, dayRange } from '../attendance/dates.ts'
import { minReportDate } from '../oj/reportInputs.ts'
import { inclusiveDates, latestIncludedDay, offsetDay } from './ranges.ts'
import { useTrainingRequest } from './useTrainingRequest.ts'

const { identity } = useAuthSession()
const today = shanghaiDate()
const start = shallowRef(today)
const end = shallowRef(today)
const range = shallowRef(false)
const filterError = shallowRef('')
const query = shallowRef({ dates: dayRange(today), page: 1 })
const { data, loading, error, reload } = useTrainingRequest(query, (token, signal, { dates, page }) =>
  getTrainingRankings(token, signal, dates, page),
)

function applyFilter() {
  const dates = inclusiveDates(start.value, range.value ? end.value : start.value)
  if (!dates) {
    filterError.value = '请选择有效的日期，结束日须不早于开始日，区间最多 366 天。'
    return
  }
  filterError.value = ''
  query.value = { dates, page: 1 }
}

function goToPage(page: number) {
  query.value = { ...query.value, page }
}

function memberRoute(id: string) {
  return id === identity.value?.id ? { name: 'me' } : { name: 'member-training', params: { userId: id } }
}
</script>

<template>
  <section aria-labelledby="ranking-heading">
    <h3 id="ranking-heading">过题排行</h3>
    <form class="filters" @submit.prevent="applyFilter">
      <label class="field">统计方式
        <select v-model="range">
          <option :value="false">单日</option>
          <option :value="true">日期区间</option>
        </select>
      </label>
      <label class="field">{{ range ? '开始日' : '统计日' }}
        <input v-model="start" type="date" :min="minReportDate" :max="latestIncludedDay" required />
      </label>
      <label v-if="range" class="field">结束日（含）
        <input v-model="end" type="date" :min="start || minReportDate" :max="latestIncludedDay" required />
      </label>
      <button type="submit">查询排行</button>
    </form>
    <p v-if="filterError" class="error" role="alert">{{ filterError }}</p>
    <p v-if="loading" role="status">正在读取排行…</p>
    <div v-else-if="error">
      <p class="error" role="alert">{{ error }}</p>
      <button type="button" @click="reload">重试排行</button>
    </div>
    <template v-else-if="data">
      <p class="hint">{{ data.start_date }} 至 {{ offsetDay(data.end_date, -1) }}（上海时间）</p>
      <p v-if="data.items.length === 0" class="hint">当前页暂无队员。</p>
      <template v-else>
        <div class="table-scroll">
          <table>
            <thead><tr><th scope="col">名次</th><th scope="col">队员</th><th scope="col">AC</th><th scope="col">覆盖（天）</th></tr></thead>
            <tbody>
              <tr v-for="row in data.items" :key="row.user_id">
                <td>{{ row.rank ?? '—' }}</td>
                <td><RouterLink :to="memberRoute(row.user_id)">{{ row.nickname }}</RouterLink></td>
                <td>{{ row.daily_solved ?? '—' }}<span v-if="!row.data_complete && row.daily_solved !== null">（已知）</span></td>
                <td>{{ row.covered_days }} / {{ row.expected_days }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p class="hint">覆盖完整的队员参与排名，同分并列。</p>
      </template>
      <div v-if="data.total_pages > 1" class="actions" aria-label="排行分页">
        <button type="button" :disabled="data.page <= 1" @click="goToPage(data.page - 1)">上一页</button>
        <span>第 {{ data.page }} / {{ data.total_pages }} 页 · 共 {{ data.total }} 人</span>
        <button type="button" :disabled="data.page >= data.total_pages" @click="goToPage(data.page + 1)">下一页</button>
      </div>
    </template>
  </section>
</template>

<style scoped>
@import './filters.css';

.table-scroll { overflow-x: auto; }
table { width: 100%; border-collapse: collapse; text-align: left; }
th, td { padding: 0.55rem 0.4rem; border-bottom: 1px solid var(--line); }
td { overflow-wrap: anywhere; }
</style>
