<script setup lang="ts">
import { computed, ref, shallowRef, watch } from 'vue'
import { reportPlatforms, type ReportPlatform } from '../../api/ojReports.ts'
import { getTrainingTrends } from '../../api/training.ts'
import { shanghaiDate } from '../attendance/dates.ts'
import { minReportDate } from '../oj/reportInputs.ts'
import { datesInRange, inclusiveDates, latestIncludedDay, offsetDay } from './ranges.ts'
import TrainingTrendChart from './TrainingTrendChart.vue'
import type { TrendLine } from './trendChart.ts'
import { useTrainingRequest } from './useTrainingRequest.ts'

const today = shanghaiDate()
const start = shallowRef(offsetDay(today, -7))
const end = shallowRef(offsetDay(today, -1))
const platform = shallowRef<ReportPlatform>('CODEFORCES')
const memberIds = ref<string[]>([])
const members = shallowRef<{ user_id: string; nickname: string }[]>([])
const filterError = shallowRef('')
const query = shallowRef({
  dates: { start_date: start.value, end_date: today },
  platform: platform.value,
  memberIds: [] as string[],
})
const { data, loading, error, reload } = useTrainingRequest(query, (token, signal, filters) =>
  getTrainingTrends(token, signal, filters.dates, filters.platform, filters.memberIds),
)

watch(data, (result) => {
  if (result && query.value.memberIds.length === 0) {
    members.value = result.members.map(({ user_id, nickname }) => ({ user_id, nickname }))
    const currentIds = new Set(members.value.map(member => member.user_id))
    memberIds.value = memberIds.value.filter(id => currentIds.has(id))
  }
})

const dates = computed(() => data.value ? datesInRange(data.value) : [])
const solvedLines = computed<TrendLine[]>(() => data.value?.members.map(member => {
  const byDate = new Map(member.daily.map(day => [day.statistic_date, day]))
  return {
    id: member.user_id,
    label: member.nickname,
    points: dates.value.map(date => {
      const day = byDate.get(date)
      return { value: day?.daily_solved ?? null, day }
    }),
  }
}) ?? [])
const ratingLines = computed<TrendLine[]>(() => data.value?.members.map(member => {
  const byDate = new Map(member.rating_trend.map(day => [day.statistic_date, day]))
  return {
    id: member.user_id,
    label: member.nickname,
    points: dates.value.map(date => {
      const point = byDate.get(date)
      return {
        value: member.rating_before === null ? null : point?.rating_change ?? null,
        rating: point?.rating,
      }
    }),
  }
}) ?? [])

function applyFilters() {
  const dates = inclusiveDates(start.value, end.value)
  if (!dates) {
    filterError.value = '请选择有效的日期，结束日须不早于开始日，区间最多 366 天。'
    return
  }
  filterError.value = ''
  query.value = { dates, platform: platform.value, memberIds: [...memberIds.value] }
}
</script>

<template>
  <section aria-labelledby="trends-heading">
    <h3 id="trends-heading">训练趋势</h3>
    <form @submit.prevent="applyFilters">
      <div class="filters">
        <label class="field">开始日
          <input v-model="start" type="date" :min="minReportDate" :max="latestIncludedDay" required />
        </label>
        <label class="field">结束日（含）
          <input v-model="end" type="date" :min="start || minReportDate" :max="latestIncludedDay" required />
        </label>
        <label class="field">Rating 平台
          <select v-model="platform">
            <option v-for="(label, key) in reportPlatforms" :key="key" :value="key">{{ label }}</option>
          </select>
        </label>
        <button type="submit">查询趋势</button>
      </div>
      <details v-if="members.length">
        <summary>筛选队员 · {{ memberIds.length ? `已选 ${memberIds.length} 人` : '全组' }}</summary>
        <fieldset class="members">
          <legend>队员（留空显示全组）</legend>
          <label v-for="member in members" :key="member.user_id">
            <input v-model="memberIds" type="checkbox" :value="member.user_id" /> {{ member.nickname }}
          </label>
        </fieldset>
        <button v-if="memberIds.length" type="button" @click="memberIds = []">清除队员选择</button>
      </details>
    </form>
    <p v-if="filterError" class="error" role="alert">{{ filterError }}</p>
    <p v-if="loading" role="status">正在读取趋势…</p>
    <div v-else-if="error">
      <p class="error" role="alert">{{ error }}</p>
      <button type="button" @click="reload">重试趋势</button>
    </div>
    <template v-else-if="data">
      <p class="hint">{{ data.start_date }} 至 {{ dates.at(-1) }}（上海时间）</p>
      <p v-if="data.members.length === 0" class="hint">当前筛选暂无队员。</p>
      <template v-else>
        <h4>每日 AC</h4>
        <TrainingTrendChart :dates="dates" :lines="solvedLines" metric="AC" />
        <h4>{{ reportPlatforms[data.platform] }} Rating 变化</h4>
        <p class="hint">相对于区间前的 Rating。缺基准或缺观测的日期留空。</p>
        <TrainingTrendChart :dates="dates" :lines="ratingLines" metric="Rating" />
      </template>
    </template>
  </section>
</template>

<style scoped>
@import './filters.css';

h4 { margin: 1rem 0 0.45rem; font-size: 1rem; }
.members {
  display: flex;
  flex-wrap: wrap;
  gap: 0.35rem 1rem;
  max-height: 9rem;
  overflow: auto;
  margin: 0.5rem 0;
  border: 1px solid var(--line);
  border-radius: 0.35rem;
}
.members label { overflow-wrap: anywhere; }
</style>
