<script setup lang="ts">
import { computed, nextTick, shallowRef, useTemplateRef } from 'vue'
import {
  attendanceErrorMessage, correctRecord, listSessionRecords,
  type AttendanceRecord, type AttendanceSession, type AttendanceStatus,
} from '../../api/attendance.ts'
import { useAuthSession } from '../../composables/useAuthSession.ts'
import AttendanceDialog from './AttendanceDialog.vue'
import AttendancePagination from './AttendancePagination.vue'
import { displayTime, shanghaiTimestamp } from './dates.ts'
import { recordLabels, sessionLabels } from './labels.ts'
import { useAttendanceList } from './useAttendanceList.ts'

const { session } = defineProps<{ session: AttendanceSession }>()
const emit = defineEmits<{ close: [] }>()
const { withSession } = useAuthSession()
const { page, data, loading, error, refresh } = useAttendanceList(
  (page, signal) => withSession(token => listSessionRecords(token, session.id, page, signal)),
  () => session.id,
)

type CorrectedStatus = Exclude<AttendanceStatus, 'PENDING'>
const editing = shallowRef<AttendanceRecord>()
const status = shallowRef<CorrectedStatus>('PRESENT')
const checkInAt = shallowRef('')
const reason = shallowRef('')
const busy = shallowRef(false)
const correctionError = shallowRef('')
const notice = shallowRef('')
const statusInputs = useTemplateRef<HTMLSelectElement[]>('status')
const statusNeedsTime = computed(() => status.value === 'PRESENT' || status.value === 'LATE')
let editButton: HTMLButtonElement | undefined

/** 仅已结案场次允许修正为缺勤或请假。 */
const correctionOptions = computed<CorrectedStatus[]>(() =>
  session.status === 'CLOSED' ? ['PRESENT', 'LATE', 'ABSENT', 'LEAVE'] : ['PRESENT', 'LATE'],
)

/** 以服务端现有值初始化修正表单，并将焦点移至表单。 */
async function edit(record: AttendanceRecord, event: MouseEvent) {
  editButton = event.currentTarget as HTMLButtonElement
  editing.value = record
  status.value = record.status !== 'PENDING' && correctionOptions.value.includes(record.status)
    ? record.status
    : 'PRESENT'
  checkInAt.value = record.check_in_at ? displayTime(record.check_in_at).replace(' ', 'T') : ''
  reason.value = ''
  correctionError.value = ''
  notice.value = ''
  await nextTick()
  statusInputs.value?.[0]?.focus()
}

/** 关闭行内表单，将键盘焦点交回对应记录。 */
async function finishEdit() {
  editing.value = undefined
  await nextTick()
  editButton?.focus()
}

/** 正常或迟到提供实际时间，缺勤或请假明确清空签到时间。 */
async function submit() {
  const record = editing.value
  if (!record || busy.value || !reason.value) return
  correctionError.value = ''
  const checkInTime = statusNeedsTime.value ? shanghaiTimestamp(checkInAt.value) : null
  if (checkInTime !== null) {
    const time = Date.parse(checkInTime)
    const late = session.late_at ? Date.parse(session.late_at) : Infinity
    const inSession = time >= Date.parse(session.start_at) && time < Date.parse(session.end_at)
    if (!inSession || (status.value === 'LATE' ? time < late : time >= late)) {
      correctionError.value = '签到时间须在场次时间内，且与所选考勤状态一致。'
      return
    }
  }

  busy.value = true
  try {
    const corrected = await withSession(token => correctRecord(token, record.id, {
      status: status.value,
      check_in_at: checkInTime,
      reason: reason.value,
    }))
    if (data.value) {
      data.value = { ...data.value, items: data.value.items.map(item => item.id === corrected.id ? corrected : item) }
    }
    notice.value = `用户 ${record.user_id} 的考勤记录已修正。`
    await finishEdit()
  } catch (failure) {
    correctionError.value = attendanceErrorMessage(failure)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <AttendanceDialog :title="`参与明细 · ${session.title}`" :busy="busy" @close="emit('close')">
    <p class="hint">{{ sessionLabels[session.status] }}<template v-if="data"> · {{ data.total }} 名参与者</template></p>
    <p v-if="notice" class="notice" role="status">{{ notice }}</p>
    <p v-if="loading" role="status">正在读取参与明细…</p>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <button v-if="error" type="button" @click="refresh">重试</button>
    <template v-if="data?.page === page">
      <p v-if="!data.items.length" class="hint">暂无参与记录。</p>
      <ul v-else class="attendance-list">
        <li v-for="record in data.items" :key="record.id">
          <h3>用户 {{ record.user_id }}</h3>
          <p>{{ recordLabels[record.status] }}</p>
          <p v-if="record.check_in_at">签到时间 {{ displayTime(record.check_in_at) }}</p>
          <div v-if="session.status !== 'CANCELLED'" class="actions">
            <button v-show="editing?.id !== record.id" type="button" :disabled="!!editing"
              @click="edit(record, $event)">修正记录</button>
          </div>
          <form v-if="editing?.id === record.id" @submit.prevent="submit">
            <fieldset class="fields" :disabled="busy">
              <div class="field">
                <label for="attendance-correction-status">考勤结果</label>
                <select id="attendance-correction-status" ref="status" v-model="status">
                  <option v-for="option in correctionOptions" :key="option" :value="option">
                    {{ recordLabels[option] }}
                  </option>
                </select>
              </div>
              <label v-if="statusNeedsTime" class="field">实际签到时间（上海）
                <input v-model="checkInAt" type="datetime-local" step="1" required />
              </label>
              <label class="field">修正原因<textarea v-model.trim="reason" rows="2" maxlength="512" required /></label>
              <p v-if="correctionError" class="error" role="alert">{{ correctionError }}</p>
              <div class="actions">
                <button type="submit" class="submit" :disabled="!reason">{{ busy ? '保存中…' : '保存修正' }}</button>
                <button type="button" @click="finishEdit">放弃修正</button>
              </div>
            </fieldset>
          </form>
        </li>
      </ul>
    </template>
    <AttendancePagination v-model="page" :pages="data?.total_pages ?? 0" :loading="loading || !!editing" />
  </AttendanceDialog>
</template>
