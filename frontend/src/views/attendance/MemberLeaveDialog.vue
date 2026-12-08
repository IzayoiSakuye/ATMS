<script setup lang="ts">
import { shallowRef, useTemplateRef } from 'vue'
import { attendanceErrorMessage, registerLeave } from '../../api/attendance.ts'
import { useAuthSession } from '../../composables/useAuthSession.ts'
import AttendanceDialog from './AttendanceDialog.vue'

const { day } = defineProps<{ day: string }>()
const emit = defineEmits<{ close: []; saved: [day: string] }>()
const { withSession } = useAuthSession()
const dialog = useTemplateRef('dialog')
const leaveDate = shallowRef(day)
const reason = shallowRef('')
const busy = shallowRef(false)
const error = shallowRef('')

/** 服务端确认登记后再显示成功，失败时保留输入。 */
async function submit() {
  if (busy.value || !leaveDate.value || !reason.value) return
  busy.value = true
  error.value = ''
  try {
    const result = await withSession(token => registerLeave(token, leaveDate.value, reason.value))
    emit('saved', result.leave_date)
    dialog.value?.close()
  } catch (failure) {
    error.value = attendanceErrorMessage(failure)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <AttendanceDialog ref="dialog" title="登记请假" :busy="busy" @close="emit('close')">
    <p class="hint">按上海日期登记，适用于当日你应参加且尚未结案的场次。</p>
    <form @submit.prevent="submit">
      <fieldset class="fields" :disabled="busy">
        <label class="field">请假日期<input v-model="leaveDate" type="date" required /></label>
        <label class="field">请假理由<textarea v-model.trim="reason" rows="3" maxlength="512" required /></label>
        <p v-if="error" class="error" role="alert">{{ error }}</p>
        <button class="submit" type="submit" :disabled="!reason">{{ busy ? '登记中…' : '确认请假' }}</button>
      </fieldset>
    </form>
  </AttendanceDialog>
</template>
