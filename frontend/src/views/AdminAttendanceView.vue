<script setup lang="ts">
import { computed, nextTick, shallowRef, useTemplateRef } from 'vue'
import { RouterLink } from 'vue-router'
import { listSessions, type AttendanceSession, type SessionStatus } from '../api/attendance.ts'
import { useAuthSession } from '../composables/useAuthSession.ts'
import AdminSessionAction from './attendance/AdminSessionAction.vue'
import AdminSessionForm from './attendance/AdminSessionForm.vue'
import AdminSessionRecords from './attendance/AdminSessionRecords.vue'
import AttendancePagination from './attendance/AttendancePagination.vue'
import { dayRange, displayTime, shanghaiDate } from './attendance/dates.ts'
import { sessionLabels } from './attendance/labels.ts'
import { useAttendanceList } from './attendance/useAttendanceList.ts'
import './attendance/attendance.css'

const { withSession, clearFeedback } = useAuthSession()
const date = shallowRef(shanghaiDate())
const status = shallowRef<SessionStatus | ''>('')
const selected = shallowRef<AttendanceSession>()
const dialog = shallowRef<'create' | 'records' | 'close' | 'cancel'>()
const notice = shallowRef('')
const statusFilter = useTemplateRef<HTMLSelectElement>('status')
const { page, data, loading, error, refresh } = useAttendanceList(
  (page, signal) => withSession(token => listSessions(token, dayRange(date.value), page, signal, status.value || undefined)),
  () => date.value ? `${date.value}/${status.value}` : '',
)
const sessions = computed(() => data.value?.page === page.value ? data.value.items : [])
let stateChanged = false

/** 行操作使用当前选中的场次；弹窗关闭后丢弃选中项。 */
function openSession(session: AttendanceSession, mode: 'records' | 'close' | 'cancel') {
  selected.value = session
  dialog.value = mode
}

/** 创建成功后切到新场次所属上海日期，便于核对。 */
function created(session: AttendanceSession) {
  date.value = shanghaiDate(new Date(session.start_at))
  status.value = ''
  page.value = 1
  notice.value = `已创建「${session.title}」。`
  refresh()
}

/** 以响应确认结束或取消，再刷新当前筛选结果。 */
function changed(session: AttendanceSession) {
  stateChanged = true
  notice.value = `「${session.title}」${sessionLabels[session.status]}。`
  if (data.value) {
    data.value = {
      ...data.value,
      items: data.value.items
        .map(item => item.id === session.id ? { ...item, ...session } : item)
        .filter(item => !status.value || item.status === status.value),
    }
  }
}

/** 状态变更可能移除触发按钮，提交后将焦点移至场次筛选。 */
async function closeDialog() {
  dialog.value = undefined
  selected.value = undefined
  if (!stateChanged) return
  stateChanged = false
  if (!sessions.value.length && page.value > 1) page.value--
  refresh()
  await nextTick()
  statusFilter.value?.focus()
}
</script>

<template>
  <div class="attendance">
    <h1>考勤管理</h1>
    <div class="actions">
      <RouterLink :to="{ name: 'admin-users' }" @click="clearFeedback">返回用户管理</RouterLink>
      <button class="submit" type="button" @click="dialog = 'create'">创建考勤场次</button>
    </div>
    <div class="attendance-toolbar">
      <label class="field">场次日期（上海时间）<input v-model="date" type="date" /></label>
      <div class="field">
        <label for="attendance-session-status">场次状态</label>
        <select id="attendance-session-status" ref="status" v-model="status">
          <option value="">全部状态</option>
          <option v-for="(label, value) in sessionLabels" :key="value" :value="value">{{ label }}</option>
        </select>
      </div>
      <button type="button" :disabled="!date || loading" @click="refresh">刷新场次</button>
    </div>
    <p v-if="notice" class="notice" role="status">{{ notice }}</p>
    <p v-if="loading" role="status">正在读取场次…</p>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <p v-if="!date" class="hint">请选择场次日期。</p>
    <p v-else-if="!loading && !error && !sessions.length" class="hint">暂无符合条件的考勤场次。</p>

    <ul v-if="sessions.length" class="attendance-list">
      <li v-for="session in sessions" :key="session.id">
        <h3>{{ session.title }}</h3>
        <p v-if="session.description" class="attendance-note">{{ session.description }}</p>
        <p>{{ sessionLabels[session.status] }}</p>
        <p>开始 {{ displayTime(session.start_at) }} · 截止 {{ displayTime(session.end_at) }}</p>
        <p v-if="session.late_at">迟到时间 {{ displayTime(session.late_at) }}</p>
        <div class="actions">
          <button type="button" @click="openSession(session, 'records')">参与明细</button>
          <button v-if="session.status === 'ACTIVE'" type="button" @click="openSession(session, 'close')">提前结束</button>
          <button v-if="session.status === 'SCHEDULED' || session.status === 'ACTIVE'" type="button"
            @click="openSession(session, 'cancel')">取消场次</button>
        </div>
      </li>
    </ul>
    <AttendancePagination v-model="page" :pages="data?.total_pages ?? 0" :loading="loading" />

    <AdminSessionForm v-if="dialog === 'create'" @saved="created" @close="closeDialog" />
    <AdminSessionRecords v-if="dialog === 'records' && selected" :session="selected" @close="closeDialog" />
    <AdminSessionAction v-if="(dialog === 'close' || dialog === 'cancel') && selected"
      :session="selected" :action="dialog" @saved="changed" @close="closeDialog" />
  </div>
</template>
