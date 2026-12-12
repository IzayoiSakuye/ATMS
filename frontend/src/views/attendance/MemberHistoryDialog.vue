<script setup lang="ts">
import { computed, shallowRef } from 'vue'
import { listHistory, listLeaves } from '../../api/attendance.ts'
import { useAuthSession } from '../../composables/useAuthSession.ts'
import AttendanceDialog from './AttendanceDialog.vue'
import AttendancePagination from './AttendancePagination.vue'
import { dayRange, displayTime } from './dates.ts'
import { recordLabels, sessionLabels } from './labels.ts'
import { useAttendanceList } from './useAttendanceList.ts'

const { day, userId } = defineProps<{ day: string; userId: string }>()
const emit = defineEmits<{ close: [] }>()
const { withSession } = useAuthSession()
const type = shallowRef<'records' | 'leaves'>('records')

const records = useAttendanceList(
  (page, signal) => withSession(token => listHistory(token, userId, dayRange(day), page, signal)),
  () => type.value === 'records' ? day : '',
)
const leaves = useAttendanceList(
  (page, signal) => withSession(token => listLeaves(token, userId, dayRange(day), page, signal)),
  () => type.value === 'leaves' ? day : '',
)
const current = computed(() => type.value === 'records' ? records : leaves)
const { data: history } = records
const { data: requests } = leaves
const page = computed({ get: () => current.value.page.value, set: value => { current.value.page.value = value } })
const result = computed(() => current.value.data.value)
const loading = computed(() => current.value.loading.value)
const error = computed(() => current.value.error.value)
</script>

<template>
  <AttendanceDialog title="本人记录" @close="emit('close')">
    <div class="attendance-toolbar">
      <div class="field">
        <label for="attendance-history-type">记录类型</label>
        <select id="attendance-history-type" v-model="type">
          <option value="records">考勤记录</option>
          <option value="leaves">请假登记</option>
        </select>
      </div>
      <p class="hint">{{ day }}（上海时间）</p>
    </div>
    <p v-if="loading" role="status">正在读取记录…</p>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <button v-if="error" type="button" @click="current.refresh">重试</button>
    <template v-if="result?.page === page">
      <p v-if="!result.items.length" class="hint">该日期暂无记录。</p>
      <ul v-else-if="type === 'records'" class="attendance-list">
        <li v-for="record in history?.items" :key="record.id">
          <h3>{{ record.session_title }}</h3>
          <p>{{ displayTime(record.session_start_at) }}</p>
          <p>{{ sessionLabels[record.session_status] }} · {{ recordLabels[record.status] }}</p>
          <p v-if="record.check_in_at">签到时间 {{ displayTime(record.check_in_at) }}</p>
        </li>
      </ul>
      <ul v-else class="attendance-list">
        <li v-for="leave in requests?.items" :key="leave.id">
          <h3>{{ leave.leave_date }}</h3>
          <p class="attendance-note">{{ leave.reason }}</p>
          <p class="hint">登记时间 {{ displayTime(leave.created_at) }}</p>
        </li>
      </ul>
    </template>
    <AttendancePagination v-model="page" :pages="result?.total_pages ?? 0" :loading="loading" />
  </AttendanceDialog>
</template>
