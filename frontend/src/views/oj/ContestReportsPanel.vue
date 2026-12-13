<script setup lang="ts">
import { onMounted, onScopeDispose, reactive, shallowRef } from 'vue'
import {
  createContestReport, listContestReports, reportErrorMessage, reportPlatforms, updateContestReport,
  type ContestInput, type ContestReport, type ReportPlatform,
} from '../../api/ojReports.ts'
import { useAuthSession } from '../../composables/useAuthSession.ts'
import { displayTime, shanghaiDate } from '../attendance/dates.ts'
import {
  maxCount, maxReportDate, minReportDate, safeContestUrl, validInteger, validReportDate, validReportUsername,
} from './reportInputs.ts'
import './reports.css'

const { withSession } = useAuthSession()
const scope = new AbortController()
const { signal } = scope
const records = shallowRef<ContestReport[]>([])
const loading = shallowRef(false)
const loadError = shallowRef('')
const saving = shallowRef(false)
const saveError = shallowRef('')
const savedMessage = shallowRef('')
const editor = shallowRef(false)
const editing = shallowRef<ContestReport>()
const draft = reactive({
  platform: 'CODEFORCES' as ReportPlatform,
  username: '',
  name: '',
  date: '',
  solved: '' as number | string,
  total: '' as number | string,
  upsolved: 0 as number | string,
  url: '',
})

onScopeDispose(() => scope.abort())
onMounted(load)

async function load() {
  if (loading.value || saving.value) return
  loading.value = true
  loadError.value = ''
  try {
    const result = await withSession(token => listContestReports(token, {}, signal))
    if (!signal.aborted) records.value = result
  } catch (failure) {
    if (!signal.aborted) loadError.value = reportErrorMessage(failure)
  } finally {
    loading.value = false
  }
}

function openEditor(record?: ContestReport) {
  editing.value = record
  Object.assign(draft, {
    platform: record?.platform ?? 'CODEFORCES', username: record?.oj_username ?? '',
    name: record?.contest_name ?? '', date: record?.contest_date ?? shanghaiDate(),
    solved: record?.solved_count ?? '', total: record?.total_problems ?? '',
    upsolved: record?.upsolved_count ?? 0, url: record?.contest_url ?? '',
  })
  saveError.value = ''
  savedMessage.value = ''
  editor.value = true
}

async function save() {
  saveError.value = ''
  savedMessage.value = ''
  const { platform, date, solved, total, upsolved } = draft
  const username = draft.username.trim()
  const name = draft.name.trim()
  const rawUrl = draft.url.trim()
  const url = safeContestUrl(rawUrl)
  if (!validReportUsername(username) || !name || [...name].length > 256 || /\p{Control}/u.test(name) || !validReportDate(date)) {
    saveError.value = '请填写有效的 OJ 用户名、比赛名称及比赛日期。'
    return
  }
  if ((solved !== '' && !validInteger(solved)) || (total !== '' && !validInteger(total))
    || !validInteger(upsolved) || (total !== '' && (solved === '' ? 0 : solved) + upsolved > total)) {
    saveError.value = '题数须为非负整数。赛中通过和赛后补题之和不得超过总题数。'
    return
  }
  if (rawUrl && (!url || [...rawUrl].length > 2048)) {
    saveError.value = '比赛链接须为有效的 HTTP 或 HTTPS 地址。'
    return
  }

  const input: ContestInput = {
    contest_name: name, contest_date: date, solved_count: solved === '' ? null : solved,
    total_problems: total === '' ? null : total, upsolved_count: upsolved, contest_url: url,
  }
  const current = editing.value
  saving.value = true
  try {
    let result: ContestReport
    if (current) {
      // 只发送更正过的字段，保留其余成绩与赛事信息。
      const changed = Object.entries(input).filter(([key, value]) => value !== current[key as keyof ContestInput])
      if (!changed.length) {
        editor.value = false
        return
      }
      result = await withSession(token => updateContestReport(token, current.report_id, Object.fromEntries(changed), signal))
    } else {
      result = await withSession(token => createContestReport(token, { ...input, platform, oj_username: username }, signal))
    }
    if (signal.aborted) return
    records.value = [result, ...records.value.filter(record => record.report_id !== result.report_id)]
      .sort((first, second) => second.contest_date.localeCompare(first.contest_date))
    savedMessage.value = current ? '已更正比赛补录。' : '已保存比赛补录。'
    editor.value = false
  } catch (failure) {
    if (!signal.aborted) saveError.value = reportErrorMessage(failure)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <section class="oj-reports" aria-labelledby="contest-reports-heading">
    <div class="report-heading">
      <h2 id="contest-reports-heading">比赛补录</h2>
      <div class="actions">
        <button type="button" :disabled="saving" @click="openEditor()">补录比赛</button>
        <button type="button" :disabled="loading || saving" @click="load">重读比赛</button>
      </div>
    </div>
    <p v-if="loading" class="hint" role="status">正在读取比赛…</p>
    <p v-if="loadError" class="error" role="alert">读取比赛失败。{{ loadError }}</p>
    <p v-if="savedMessage" class="notice" role="status">{{ savedMessage }}</p>

    <form v-if="editor" class="report-form" @submit.prevent="save">
      <h3>{{ editing ? '更正比赛' : '填写比赛' }}</h3>
      <p v-if="editing" class="hint">{{ reportPlatforms[editing.platform] }} · {{ editing.oj_username }}</p>
      <fieldset class="report-fields fields" :disabled="saving">
        <template v-if="!editing">
          <label class="field">比赛平台
            <select v-model="draft.platform">
              <option v-for="(label, value) in reportPlatforms" :key="value" :value="value">{{ label }}</option>
            </select>
          </label>
          <label class="field">比赛 OJ 用户名
            <input v-model="draft.username" type="text" required autocomplete="off" spellcheck="false" />
          </label>
        </template>
        <label class="field">比赛名称
          <input v-model="draft.name" type="text" required />
        </label>
        <label class="field">比赛日期（上海）
          <input v-model="draft.date" type="date" :min="minReportDate" :max="maxReportDate" required />
        </label>
        <label class="field">赛中通过（选填）
          <input v-model="draft.solved" type="number" min="0" :max="maxCount" step="1" />
        </label>
        <label class="field">赛后补题
          <input v-model="draft.upsolved" type="number" min="0" :max="maxCount" step="1" required />
        </label>
        <label class="field">总题数（选填）
          <input v-model="draft.total" type="number" min="0" :max="maxCount" step="1" />
        </label>
        <label class="field">比赛链接（选填）
          <input v-model="draft.url" type="url" placeholder="https://" />
        </label>
      </fieldset>
      <p v-if="saveError" class="error" role="alert">{{ saveError }}</p>
      <div class="actions">
        <button class="submit" type="submit" :disabled="saving || loading">{{ saving ? '正在保存…' : '保存比赛补录' }}</button>
        <button type="button" :disabled="saving" @click="editor = false">取消</button>
      </div>
    </form>

    <p v-if="!loading && !loadError && !records.length" class="hint">暂无比赛补录。</p>
    <ul v-if="records.length" class="report-list">
      <li v-for="record in records" :key="record.report_id" class="report-item">
        <div class="report-heading">
          <strong>{{ record.contest_name }}</strong>
          <button type="button" :disabled="saving" @click="openEditor(record)">更正比赛</button>
        </div>
        <p>{{ reportPlatforms[record.platform] }} · {{ record.oj_username }} · <time :datetime="record.contest_date">{{ record.contest_date }}</time></p>
        <p>赛中通过 {{ record.solved_count ?? '未知' }} · 赛后补题 {{ record.upsolved_count }} · 总题数 {{ record.total_problems ?? '未知' }}</p>
        <p class="hint">
          更新于 <time :datetime="record.updated_at">{{ displayTime(record.updated_at) }}</time>（上海时间）
          <a v-if="safeContestUrl(record.contest_url)" :href="safeContestUrl(record.contest_url) ?? undefined"
            target="_blank" rel="noopener noreferrer">打开比赛链接</a>
        </p>
      </li>
    </ul>
  </section>
</template>
