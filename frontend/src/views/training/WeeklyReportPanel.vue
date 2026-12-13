<script setup lang="ts">
import { computed, shallowRef } from 'vue'
import { authErrorMessage } from '../../api/auth.ts'
import { ApiError } from '../../api/request.ts'
import { getTrainingWeeklyReport } from '../../api/training.ts'
import { minReportDate, validReportDate } from '../oj/reportInputs.ts'
import { useTrainingRequest } from './useTrainingRequest.ts'
import WeeklyReportPreview from './WeeklyReportPreview.vue'
import { downloadWeeklyReportCsv } from './weeklyReportCsv.ts'

const weekStart = shallowRef('')
const query = computed(() => {
  const day = weekStart.value
  if (!day) return ''
  if (validReportDate(day) && new Date(`${day}T00:00:00Z`).getUTCDay() === 1) return day
})

const { data, error, loading, reload } = useTrainingRequest(query, getTrainingWeeklyReport, failure => {
  if (failure instanceof ApiError && failure.code === 'INVALID_DATE_RANGE') {
    return '请选择一个已结束自然周的周一（上海时间）。'
  }
  return authErrorMessage(failure)
})
const report = computed(() => {
  if (query.value === undefined) return
  if (!query.value || data.value?.week_start === query.value) return data.value
})

function downloadCsv() {
  if (report.value) downloadWeeklyReportCsv(report.value)
}

function printReport() {
  if (report.value) window.print()
}
</script>

<template>
  <section class="weekly-report" aria-labelledby="weekly-report-heading">
    <div class="weekly-report-controls">
      <h2 id="weekly-report-heading">导出数据</h2>
      <div class="filters">
        <label class="field">
          周起始日（周一）
          <input v-model.lazy="weekStart" type="date" :min="minReportDate" aria-describedby="weekly-report-week-help" />
        </label>
        <button type="button" @click="weekStart = ''">最近已结束周</button>
      </div>
      <p id="weekly-report-week-help" class="hint">按上海时间选周，周一至周日均纳入统计。留空时读取最近已结束的自然周。</p>
      <p v-if="query === undefined" class="error" role="alert">请选择有效的周一日期。</p>
      <p v-else-if="loading" role="status">正在读取训练周报…</p>
      <div v-else-if="error">
        <p class="error" role="alert">{{ error }}</p>
        <button type="button" @click="reload">重试训练周报</button>
      </div>
      <div class="actions">
        <button type="button" :disabled="!report" @click="downloadCsv">下载 CSV</button>
        <button type="button" :disabled="!report" aria-describedby="weekly-report-print-help" @click="printReport">
          打印／保存为 PDF
        </button>
      </div>
      <p id="weekly-report-print-help" class="hint">在浏览器打印窗口选择「保存为 PDF」。</p>
    </div>
    <WeeklyReportPreview v-if="report" :report="report" />
  </section>
</template>

<style scoped>
@import './filters.css';

.weekly-report { margin-top: 2rem; }
.actions button:disabled { opacity: 0.6; cursor: default; }
</style>
