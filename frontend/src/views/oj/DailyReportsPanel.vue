<script setup lang="ts">
import { computed, onMounted, onScopeDispose, reactive, shallowRef, watch } from 'vue'
import { listOjAccounts, type OjAccount } from '../../api/oj.ts'
import {
  listDailyReports, reportErrorMessage, reportPlatforms, saveDailyReport,
  type DailyReport, type ReportPlatform,
} from '../../api/ojReports.ts'
import { useAuthSession } from '../../composables/useAuthSession.ts'
import { displayTime, shanghaiDate } from '../attendance/dates.ts'
import { maxCount, minRating, minReportDate, validInteger, validReportDate, validReportUsername } from './reportInputs.ts'
import { useDailyRefresh } from './useDailyRefresh.ts'
import './reports.css'

const props = defineProps<{ userId: string; binding?: OjAccount | null; syncActive: boolean; syncRevision: number }>()
const emit = defineEmits<{ refreshBinding: [] }>()
const { withSession } = useAuthSession()
const scope = new AbortController()
const today = shallowRef(shanghaiDate())
const date = shallowRef(today.value)
const platform = shallowRef<ReportPlatform>('CODEFORCES')
const records = shallowRef<DailyReport[]>([])
const loading = shallowRef(false)
const loadError = shallowRef('')
const saving = shallowRef(false)
const saveError = shallowRef('')
const savedMessage = shallowRef('')
const editing = shallowRef<DailyReport>()
const draft = reactive<{ username: string; submissions: number | string; solved: number | string; rating: number | string }>({
  username: props.binding?.oj_username ?? '', submissions: '', solved: '', rating: '',
})
let read: AbortController | undefined
let clock: ReturnType<typeof setInterval> | undefined

onMounted(() => {
  clock = setInterval(() => { today.value = shanghaiDate() }, 15_000)
})
onScopeDispose(() => {
  clearInterval(clock)
  scope.abort()
  read?.abort()
})

const coverageLabels = { COMPLETE: '完整', PARTIAL: '不完整', MISSING: '缺失' }

function sameUsername(first: string, second: string) {
  return platform.value === 'CODEFORCES' ? first.toLowerCase() === second.toLowerCase() : first === second
}

async function load() {
  read?.abort()
  if (!validReportDate(date.value)) return
  const { signal } = read = new AbortController()
  loadError.value = ''
  loading.value = true
  try {
    const filter = { platform: platform.value, date_from: date.value, date_to: date.value }
    const result = await withSession(token => listDailyReports(token, filter, signal))
    if (!signal.aborted) records.value = result
  } catch (failure) {
    if (!signal.aborted) loadError.value = reportErrorMessage(failure)
  } finally {
    if (!signal.aborted) loading.value = false
  }
}

function resetDraft(username: string) {
  editing.value = undefined
  Object.assign(draft, { username, submissions: '', solved: '', rating: '' })
  saveError.value = ''
  savedMessage.value = ''
}

watch([platform, date], () => {
  records.value = []
  loading.value = false
  loadError.value = ''
  resetDraft(platform.value === 'CODEFORCES' ? props.binding?.oj_username ?? '' : '')
  void load()
}, { immediate: true, flush: 'sync' })

watch(() => props.binding?.oj_username, (next, previous) => {
  if (platform.value === 'CODEFORCES' && !editing.value && !saving.value
    && draft.submissions === '' && draft.solved === '' && draft.rating === ''
    && (!draft.username || draft.username === previous)) {
    draft.username = next ?? ''
  }
})

watch(() => props.syncRevision, () => {
  if (platform.value === 'CODEFORCES') void load()
})

function edit(record: DailyReport) {
  resetDraft(record.oj_username)
  editing.value = record
  draft.submissions = record.daily_submissions ?? ''
  draft.solved = record.daily_solved ?? ''
  draft.rating = record.rating ?? ''
}

function useBinding() {
  if (!props.binding) return
  const existing = records.value.find(row => row.account_id === props.binding?.id)
  if (existing) edit(existing)
  else resetDraft(props.binding.oj_username)
}

async function save() {
  const todayNow = shanghaiDate()
  const { submissions, solved, rating } = draft
  const username = draft.username.trim()
  saveError.value = ''
  savedMessage.value = ''
  if (!validReportDate(date.value) || date.value > todayNow || !validReportUsername(username)
    || !validInteger(submissions) || !validInteger(solved) || solved > submissions
    || (rating !== '' && !validInteger(rating, minRating))) {
    saveError.value = '请检查日期和 OJ 用户名。提交与通过数须为非负整数，且通过数不得超过提交数。Rating 可留空或填写整数。'
    return
  }
  const editingRecord = editing.value
  const input = {
    platform: platform.value, statistic_date: date.value, oj_username: username,
    daily_submissions: submissions, daily_solved: solved, rating: rating === '' ? null : rating,
  }
  const { signal } = scope
  saving.value = true
  try {
    if (editingRecord && input.platform === 'CODEFORCES') {
      // PUT 根据用户名解析当前归属。旧绑定和被当前绑定接管的同名手填账号无法按旧 ID 更正。
      const bindings = await withSession(token => listOjAccounts(token, props.userId, signal, true))
      const active = bindings.find(item => item.binding_status === 'ACTIVE' && sameUsername(item.oj_username, username))
      if (active ? active.id !== editingRecord.account_id : bindings.some(item => item.id === editingRecord.account_id)) {
        saveError.value = '该历史账号无法按原记录更正。请选择当前绑定，或新建手填日报。'
        return
      }
    }
    const result = await withSession(token => saveDailyReport(token, input, signal))
    if (signal.aborted) return
    records.value = [...records.value.filter(row => row.account_id !== result.account_id), result]
    editing.value = result
    savedMessage.value = editingRecord && editingRecord.account_id !== result.account_id
      ? '绑定归属已变化，提交内容已保存到当前账号。' : '已保存手填日报。'
    await load()
  } catch (failure) {
    if (!signal.aborted) saveError.value = reportErrorMessage(failure)
  } finally {
    saving.value = false
  }
}

const {
  target, pending, awaitingStatus, message: refreshMessage, error: refreshError, start, retryStatus,
} = useDailyRefresh(() => props.binding, current => {
  if (platform.value === 'CODEFORCES' && date.value === current.date) void load()
}, () => emit('refreshBinding'))

const chosenBinding = computed(() => {
  const binding = props.binding
  if (platform.value === 'CODEFORCES' && binding?.binding_status === 'ACTIVE'
    && sameUsername(binding.oj_username, draft.username.trim())
    && (!editing.value || editing.value.account_id === binding.id)) return binding
})

const refreshHint = computed(() => {
  if (platform.value !== 'CODEFORCES') return '自动获取仅支持已核验的 Codeforces 绑定。'
  if (props.binding === undefined) return '当前无法确认 Codeforces 绑定，请查看上方绑定状态。'
  if (!props.binding) return '绑定并核验 Codeforces 账号后可自动获取。'
  if (!chosenBinding.value) return '请选择当前已核验的 Codeforces 绑定。'
  if (!validReportDate(date.value) || date.value >= today.value) return '自动获取仅支持已结束的上海自然日，今天可手填。'
  if (props.syncActive && !showsRefreshResult.value) return '当前有同步任务，请在任务结束后重试。'
  return ''
})

const showsRefreshResult = computed(() => chosenBinding.value?.id === target.value?.accountId
  && date.value === target.value?.date)

function startRefresh() {
  const binding = chosenBinding.value
  if (binding && !props.syncActive && !refreshHint.value && date.value < shanghaiDate()) void start(binding, date.value)
}
</script>

<template>
  <section class="oj-reports" aria-labelledby="daily-reports-heading">
    <h2 id="daily-reports-heading">OJ 日报</h2>
    <fieldset class="report-fields fields" :disabled="saving">
      <label class="field">日报平台
        <select v-model="platform">
          <option v-for="(label, value) in reportPlatforms" :key="value" :value="value">{{ label }}</option>
        </select>
      </label>
      <label class="field">统计日期（上海）
        <input v-model="date" type="date" :min="minReportDate" :max="today" required />
      </label>
    </fieldset>

    <div v-if="validReportDate(date)" aria-label="生效日报" :aria-busy="loading">
      <p v-if="loading" class="hint" role="status">正在读取日报…</p>
      <p v-if="loadError" class="error" role="alert">读取日报失败。{{ loadError }}</p>
      <button v-if="loadError" type="button" @click="load">重读日报</button>
      <p v-if="!loading && !loadError && !records.length" class="hint">该平台当天的日报缺失。</p>
      <ul v-if="records.length" class="report-list">
        <li v-for="record in records" :key="record.account_id" class="report-item">
          <div class="report-heading">
            <strong>{{ record.oj_username }} <small class="hint">账号 #{{ record.account_id }}</small></strong>
            <button type="button" :disabled="saving" @click="edit(record)">更正日报</button>
          </div>
          <p>提交 {{ record.daily_submissions ?? '未知' }} · 通过 {{ record.daily_solved ?? '未知' }} · Rating {{ record.rating ?? '未知' }}</p>
          <p class="hint">
            {{ coverageLabels[record.coverage] }} · 来源 {{ record.source === 'MANUAL' ? '手填' : record.source === 'AUTO' ? '自动' : '未知' }}
            <template v-if="record.updated_at">
              · 更新于 <time :datetime="record.updated_at">{{ displayTime(record.updated_at) }}</time>（上海时间）
            </template>
          </p>
        </li>
      </ul>
    </div>

    <form class="report-form" @submit.prevent="save">
      <h3>{{ editing ? '更正日报' : '填写日报' }}</h3>
      <fieldset class="report-fields fields" :disabled="saving">
        <label class="field">OJ 用户名
          <input v-model="draft.username" type="text" :readonly="!!editing" required autocomplete="off" spellcheck="false" />
        </label>
        <label class="field">当日提交数
          <input v-model="draft.submissions" type="number" min="0" :max="maxCount" step="1" required />
        </label>
        <label class="field">当日通过题数（去重）
          <input v-model="draft.solved" type="number" min="0" :max="maxCount" step="1" required />
        </label>
        <label class="field">Rating（选填）
          <input v-model="draft.rating" type="number" :min="minRating" :max="maxCount" step="1" />
        </label>
      </fieldset>
      <div class="actions">
        <button class="submit" type="submit" :disabled="saving || !validReportDate(date) || date > today">
          {{ saving ? '正在保存…' : '保存手填日报' }}
        </button>
        <button v-if="editing" type="button" :disabled="saving" @click="resetDraft('')">填写其他账号</button>
        <button v-if="platform === 'CODEFORCES' && binding && !chosenBinding" type="button" :disabled="saving" @click="useBinding">
          选用绑定账号 {{ binding.oj_username }}
        </button>
      </div>
      <p v-if="saveError" class="error" role="alert">{{ saveError }}</p>
      <p v-if="savedMessage" class="notice" role="status">{{ savedMessage }}</p>
    </form>

    <div class="report-refresh">
      <button type="button" :disabled="!!refreshHint || syncActive || pending || awaitingStatus || saving" @click="startRefresh">
        自动获取该日报
      </button>
      <p v-if="refreshHint" class="hint">{{ refreshHint }}</p>
      <template v-if="showsRefreshResult">
        <p v-if="refreshMessage" class="hint" role="status">{{ refreshMessage }}</p>
        <p v-if="refreshError" class="error" role="alert">{{ refreshError }}</p>
      </template>
      <p v-else-if="target && (pending || awaitingStatus)" class="hint" role="status">
        {{ target.username }} 的 {{ target.date }} 日报仍在等待同步结果。
      </p>
      <button v-if="awaitingStatus && !pending" type="button" @click="retryStatus">重查同步状态</button>
    </div>
  </section>
</template>
