<script setup lang="ts">
import { computed } from 'vue'
import type { TrainingWeeklyReport } from '../../api/training.ts'

const { report } = defineProps<{ report: TrainingWeeklyReport }>()
const tables = computed(() => [
  {
    title: '每日全队数据',
    label: '日期',
    rows: report.daily.map(day => ({ id: day.statistic_date, label: day.statistic_date, totals: day.totals })),
  },
  {
    title: '成员周数据',
    label: '队员',
    rows: report.members.map(member => ({ id: member.user_id, label: member.nickname, totals: member.totals })),
  },
])
</script>

<template>
  <article class="weekly-report-preview" aria-labelledby="weekly-report-title">
    <h3 id="weekly-report-title">全队训练周报</h3>
    <p>
      <time :datetime="report.week_start">{{ report.week_start }}</time> 至
      <time :datetime="report.week_end">{{ report.week_end }}</time>（含周日，上海时间）
    </p>
    <p>{{ report.summary }}</p>
    <p>{{ report.metric_description }}</p>
    <p>日报覆盖按成员 × 日期计算。部分覆盖只计入已知数据，「未知」表示该指标无可确认值。</p>
    <dl class="report-totals">
      <div><dt>提交数</dt><dd>{{ report.totals.submissions ?? '未知' }}</dd></div>
      <div><dt>逐日 AC 合计</dt><dd>{{ report.totals.daily_solved ?? '未知' }}</dd></div>
      <div><dt>有已知日报的成员</dt><dd>{{ report.members_with_reports }} / {{ report.team_size }}</dd></div>
      <div>
        <dt>日报覆盖（成员日）</dt>
        <dd>{{ report.totals.coverage.recorded_slots }} / {{ report.totals.coverage.expected_slots }}</dd>
      </div>
    </dl>
    <p>
      完整 {{ report.totals.coverage.complete_slots }} · 部分 {{ report.totals.coverage.partial_slots }}
      · 缺失 {{ report.totals.coverage.missing_slots }}
    </p>
    <p v-if="!report.totals.coverage.recorded_slots">该周暂无可确认的日报数据。</p>
    <section v-for="table in tables" :key="table.label">
      <h4>{{ table.title }}</h4>
      <p v-if="!table.rows.length">当前暂无在队成员。</p>
      <div v-else class="report-table-scroll" role="region" :aria-label="table.title" tabindex="0">
        <table class="report-table" :aria-label="table.title">
          <thead>
            <tr>
              <th scope="col">{{ table.label }}</th>
              <th scope="col">提交数</th>
              <th scope="col">逐日 AC 合计</th>
              <th scope="col">覆盖</th>
              <th scope="col">完整</th>
              <th scope="col">部分</th>
              <th scope="col">缺失</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="{ id, label, totals } in table.rows" :key="id">
              <th scope="row" class="row-label">{{ label }}</th>
              <td>{{ totals.submissions ?? '未知' }}</td>
              <td>{{ totals.daily_solved ?? '未知' }}</td>
              <td>{{ totals.coverage.recorded_slots }} / {{ totals.coverage.expected_slots }}</td>
              <td>{{ totals.coverage.complete_slots }}</td>
              <td>{{ totals.coverage.partial_slots }}</td>
              <td>{{ totals.coverage.missing_slots }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>
  </article>
</template>

<style scoped>
.weekly-report-preview { margin-top: 1.25rem; }
.report-totals { display: flex; flex-wrap: wrap; gap: 0.75rem 1.5rem; }
.report-totals dd { margin: 0.25rem 0 0; font-weight: 650; }
.report-table-scroll { overflow-x: auto; }
.report-table { width: 100%; min-width: 30rem; border-collapse: collapse; text-align: left; }
.report-table :is(th, td) { padding: 0.45rem 0.35rem; border-bottom: 1px solid #d9e1ee; }
.row-label { width: 28%; overflow-wrap: anywhere; white-space: pre-wrap; }

@media print {
  .weekly-report-preview { margin: 0; color: #000; font-size: 10pt; }
  .weekly-report-preview :is(h3, h4) { break-after: avoid; }
  .report-table-scroll { overflow: visible; }
  .report-table { min-width: 0; table-layout: fixed; }
  .report-table thead { display: table-header-group; }
  .report-table tr, .report-totals { break-inside: avoid; }
}
</style>

<style>
@media print {
  body:has(.weekly-report-preview) { background: #fff; }
  body:has(.weekly-report-preview) .auth-shell,
  body:has(.weekly-report-preview) .auth-shell > .card {
    display: block;
    width: auto;
    min-height: 0;
    margin: 0;
    padding: 0;
    border: 0;
  }
  .auth-shell > .card:has(> .weekly-report > .weekly-report-preview) > :not(.weekly-report),
  .weekly-report:has(> .weekly-report-preview) > .weekly-report-controls {
    display: none;
  }
  .weekly-report:has(> .weekly-report-preview) { margin: 0; }
}
</style>
