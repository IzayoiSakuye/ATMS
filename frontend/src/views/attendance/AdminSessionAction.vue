<script setup lang="ts">
import { shallowRef, useTemplateRef } from 'vue'
import { attendanceErrorMessage, changeSessionState, type AttendanceSession } from '../../api/attendance.ts'
import { useAuthSession } from '../../composables/useAuthSession.ts'
import AttendanceDialog from './AttendanceDialog.vue'

const { session, action } = defineProps<{ session: AttendanceSession; action: 'cancel' | 'close' }>()
const emit = defineEmits<{ close: []; saved: [session: AttendanceSession] }>()
const { withSession } = useAuthSession()
const dialog = useTemplateRef('dialog')
const busy = shallowRef(false)
const error = shallowRef('')

/** 明确确认后提交状态变更，失败时保留弹窗和原筛选。 */
async function submit() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    const updated = await withSession(token => changeSessionState(token, session.id, action))
    emit('saved', updated)
    dialog.value?.close()
  } catch (failure) {
    error.value = attendanceErrorMessage(failure)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <AttendanceDialog ref="dialog" :title="action === 'cancel' ? '取消考勤' : '提前结束考勤'"
    :busy="busy" @close="emit('close')">
    <p>场次「{{ session.title }}」</p>
    <p v-if="action === 'cancel'">取消后将停止签到，已有记录会保留。</p>
    <p v-else>结束后将停止签到，并结算尚未签到的参与者。</p>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <button type="button" class="submit" :disabled="busy" @click="submit">
      {{ busy ? '处理中…' : action === 'cancel' ? '确认取消场次' : '确认提前结束' }}
    </button>
  </AttendanceDialog>
</template>
