<script setup lang="ts">
import { reactive, shallowRef, useTemplateRef } from 'vue'
import { attendanceErrorMessage, createSession, type AttendanceSession } from '../../api/attendance.ts'
import { useAuthSession } from '../../composables/useAuthSession.ts'
import AttendanceDialog from './AttendanceDialog.vue'
import { shanghaiTimestamp } from './dates.ts'

const emit = defineEmits<{ close: []; saved: [session: AttendanceSession] }>()
const { withSession } = useAuthSession()
const dialog = useTemplateRef('dialog')
const fields = reactive({ title: '', description: '', start: '', late: '', end: '', participants: '' })
const scope = shallowRef<'all' | 'selected'>('all')
const error = shallowRef('')
const busy = shallowRef(false)

/** 校验时间关系和字符串名单，保留 BIGINT ID 的原始精度。 */
async function submit() {
  if (busy.value) return
  error.value = ''
  if (!fields.title) {
    error.value = '请输入场次名称。'
    return
  }

  const start = shanghaiTimestamp(fields.start)
  const end = shanghaiTimestamp(fields.end)
  const late = fields.late ? shanghaiTimestamp(fields.late) : null
  const startTime = Date.parse(start)
  const endTime = Date.parse(end)
  if (!(endTime > startTime) || (late && !(Date.parse(late) >= startTime && Date.parse(late) < endTime))) {
    error.value = '截止时间须晚于开始时间，迟到时间须位于开始与截止之间（可等于开始）。'
    return
  }

  const participants = [...new Set(fields.participants.split(/[,，\s]+/).filter(Boolean))]
  if (scope.value === 'selected' && (!participants.length || participants.some(id => !/^[1-9][0-9]*$/.test(id)))) {
    error.value = '请输入有效的用户 ID，可用逗号或空白分隔。'
    return
  }

  busy.value = true
  try {
    const session = await withSession(token => createSession(token, {
      title: fields.title,
      description: fields.description,
      start_at: start,
      late_at: late,
      end_at: end,
      ...(scope.value === 'selected' ? { participant_user_ids: participants } : {}),
    }))
    emit('saved', session)
    dialog.value?.close()
  } catch (failure) {
    error.value = attendanceErrorMessage(failure)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <AttendanceDialog ref="dialog" title="创建考勤场次" :busy="busy" @close="emit('close')">
    <form @submit.prevent="submit">
      <fieldset class="fields" :disabled="busy">
        <label class="field">场次名称<input v-model.trim="fields.title" maxlength="128" required /></label>
        <label class="field">说明（可选）<textarea v-model.trim="fields.description" rows="2" maxlength="512" /></label>
        <label class="field">开始时间（上海）<input v-model="fields.start" type="datetime-local" required /></label>
        <label class="field">迟到时间（上海，可选）<input v-model="fields.late" type="datetime-local" /></label>
        <label class="field">截止时间（上海）<input v-model="fields.end" type="datetime-local" required /></label>
        <div class="field">
          <label for="attendance-scope">参与范围</label>
          <select id="attendance-scope" v-model="scope">
            <option value="all">全体有效队员</option>
            <option value="selected">指定参与者</option>
          </select>
        </div>
        <label v-if="scope === 'selected'" class="field">
          参与者 ID（用逗号或空白分隔）
          <textarea v-model.trim="fields.participants" rows="2" required />
        </label>
        <p v-if="error" class="error" role="alert">{{ error }}</p>
        <button class="submit" type="submit">{{ busy ? '创建中…' : '确认创建' }}</button>
      </fieldset>
    </form>
  </AttendanceDialog>
</template>
