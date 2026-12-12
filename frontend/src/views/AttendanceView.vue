<script setup lang="ts">
import { computed, onMounted, onUnmounted, shallowRef } from 'vue'
import { RouterLink } from 'vue-router'
import { attendanceErrorMessage, checkIn, listSessions, type AttendanceRecord, type ListedSession } from '../api/attendance.ts'
import { useAuthSession } from '../composables/useAuthSession.ts'
import AttendancePagination from './attendance/AttendancePagination.vue'
import MemberHistoryDialog from './attendance/MemberHistoryDialog.vue'
import MemberLeaveDialog from './attendance/MemberLeaveDialog.vue'
import { dayRange, displayTime, shanghaiDate } from './attendance/dates.ts'
import { recordLabels, sessionLabels } from './attendance/labels.ts'
import { useAttendanceList } from './attendance/useAttendanceList.ts'
import './attendance/attendance.css'

const { identity, withSession, clearFeedback } = useAuthSession()
const date = shallowRef(shanghaiDate())
const dialog = shallowRef<'leave' | 'history'>()
const signingIn = shallowRef('')
const actionError = shallowRef('')
const notice = shallowRef('')
const { page, data, loading, error, refresh } = useAttendanceList(
  (page, signal) => withSession(token => listSessions(token, dayRange(date.value), page, signal)),
  () => date.value,
)
const sessions = computed(() => data.value?.page === page.value
  ? data.value.items.filter((session): session is ListedSession & { my_record: AttendanceRecord } => !!session.my_record)
  : [],
)
const hasUpcomingSession = computed(() => sessions.value.some(
  session => session.status === 'ACTIVE' || session.status === 'SCHEDULED',
))
let statusTimer: ReturnType<typeof setInterval>

/** 重新读取尚未结束的场次，以服务端状态更新签到入口。 */
onMounted(() => {
  statusTimer = setInterval(() => {
    if (hasUpcomingSession.value && !loading.value && !signingIn.value) refresh()
  }, 30_000)
})
onUnmounted(() => clearInterval(statusTimer))

/** 仅为进行中的场次提供签到入口，最终资格与结果由服务端确认。 */
function canCheckIn(session: ListedSession) {
  return session.status === 'ACTIVE' && !session.my_record?.check_in_at &&
    (session.my_record?.status === 'PENDING' || session.my_record?.status === 'LEAVE')
}

/** 防止重复提交，并用响应中的状态和签到时间更新当前记录。 */
async function submitCheckIn(session: ListedSession) {
  if (signingIn.value || loading.value || !canCheckIn(session)) return
  signingIn.value = session.id
  actionError.value = ''
  notice.value = ''
  try {
    const record = await withSession(token => checkIn(token, session.id))
    if (data.value) {
      data.value = {
        ...data.value,
        items: data.value.items.map(item => item.id === record.session_id ? { ...item, my_record: record } : item),
      }
    }
    notice.value = `${session.title}：${recordLabels[record.status]}`
  } catch (failure) {
    actionError.value = attendanceErrorMessage(failure)
    refresh()
  } finally {
    signingIn.value = ''
  }
}

/** 登记确认后提示所选上海日期。 */
function leaveSaved(day: string) {
  actionError.value = ''
  notice.value = `${day} 请假已登记。`
}
</script>

<template>
  <div class="attendance">
    <h1>我的考勤</h1>
    <div class="actions">
      <RouterLink :to="{ name: 'me' }" @click="clearFeedback">返回个人主页</RouterLink>
      <button type="button" @click="dialog = 'leave'">登记请假</button>
      <button type="button" :disabled="!date" @click="dialog = 'history'">查看本人记录</button>
    </div>

    <div class="attendance-toolbar">
      <label class="field">场次日期（上海时间）<input v-model="date" type="date" :disabled="!!signingIn" /></label>
      <button type="button" :disabled="!date || loading || !!signingIn" @click="refresh">刷新场次</button>
    </div>
    <p v-if="notice" class="notice" role="status">{{ notice }}</p>
    <p v-if="actionError" class="error" role="alert">{{ actionError }}</p>
    <p v-if="loading && !sessions.length" role="status">正在读取场次…</p>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <p v-if="!date" class="hint">请选择场次日期。</p>
    <p v-else-if="!loading && !error && !sessions.length" class="hint">该页暂无你参与的考勤场次。</p>

    <ul v-if="sessions.length" class="attendance-list">
      <li v-for="session in sessions" :key="session.id">
        <h3>{{ session.title }}</h3>
        <p v-if="session.description" class="attendance-note">{{ session.description }}</p>
        <p>{{ sessionLabels[session.status] }} · {{ recordLabels[session.my_record.status] }}</p>
        <p>开始 {{ displayTime(session.start_at) }} · 截止 {{ displayTime(session.end_at) }}</p>
        <p v-if="session.my_record.check_in_at">签到时间 {{ displayTime(session.my_record.check_in_at) }}</p>
        <div v-if="canCheckIn(session)" class="actions">
          <button type="button" class="submit" :disabled="!!signingIn || loading" @click="submitCheckIn(session)">
            {{ signingIn === session.id ? '签到中…' : '签到' }}
          </button>
        </div>
      </li>
    </ul>
    <AttendancePagination v-model="page" :pages="data?.total_pages ?? 0" :loading="loading || !!signingIn" />

    <MemberLeaveDialog v-if="dialog === 'leave'" :day="date || shanghaiDate()" @saved="leaveSaved" @close="dialog = undefined" />
    <MemberHistoryDialog v-if="dialog === 'history' && identity" :day="date" :user-id="identity.id"
      @close="dialog = undefined" />
  </div>
</template>
