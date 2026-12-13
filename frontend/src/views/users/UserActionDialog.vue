<script setup lang="ts">
import { computed, onScopeDispose, reactive, shallowRef, useTemplateRef, watch } from 'vue'
import { isPasswordInputValid, type Identity } from '../../api/auth.ts'
import {
  createUser, getUser, updateUserRole, updateUserStatus, userErrorMessage,
  type AssignableRole, type ProfilePatch, type UserStatus,
} from '../../api/users.ts'
import { useAuthSession } from '../../composables/useAuthSession.ts'
import AttendanceDialog from '../attendance/AttendanceDialog.vue'
import { roleLabels, statusLabels } from '../identityLabels.ts'
import { canManageOtherUser, type UserAction } from './userActions.ts'
import UserProfileForm from './UserProfileForm.vue'

const { action } = defineProps<{ action: UserAction }>()
const emit = defineEmits<{ close: []; saved: [message: string] }>()
const {
  identity, withSession, saveUserProfile, resetUserPassword, clearFeedback, notice, error: sessionError,
} = useAuthSession()

const titles = { create: '开通账号', detail: '用户详情', edit: '编辑资料', status: '变更状态', role: '调整角色', reset: '重置临时密码' }
const dialog = useTemplateRef('dialog')
const target = action.kind === 'create' ? undefined : action.target
const loading = shallowRef(false)
const loadError = shallowRef('')
const profile = shallowRef<Identity>()
const retry = shallowRef(0)
const saving = shallowRef(false)
const error = shallowRef('')
const fields = reactive({ username: '', nickname: '', grade: '', email: '', password: '' })
const role = shallowRef<AssignableRole>(action.kind === 'role' && target?.role === 'MEMBER' ? 'ADMIN' : 'MEMBER')
const status = shallowRef<UserStatus>(target?.status ?? 'ACTIVE')
const superAdmin = computed(() => identity.value?.role === 'SUPER_ADMIN')
const editGrade = computed(() => !!profile.value && canManageOtherUser(identity.value, profile.value))
const canEdit = computed(() => !!profile.value && (editGrade.value || profile.value.id === identity.value?.id))

watch(retry, async (_, __, onCleanup) => {
  if (!target || (action.kind !== 'detail' && action.kind !== 'edit')) return
  const controller = new AbortController()
  onCleanup(() => controller.abort())
  loading.value = true
  loadError.value = ''
  try {
    const result = await withSession(token => getUser(token, target.id, controller.signal))
    if (!controller.signal.aborted) profile.value = result
  } catch (failure) {
    if (!controller.signal.aborted) loadError.value = userErrorMessage(failure)
  } finally {
    if (!controller.signal.aborted) loading.value = false
  }
}, { immediate: true })

onScopeDispose(() => { fields.password = '' })

async function save(operation: () => Promise<string>) {
  if (saving.value) return
  saving.value = true
  error.value = ''
  try {
    const message = await operation()
    dialog.value?.close()
    emit('saved', message)
  } catch (failure) {
    error.value = userErrorMessage(failure)
  } finally {
    saving.value = false
  }
}

function submitCreate() {
  if (!fields.username || [...fields.username].length > 64 ||
      !fields.nickname || [...fields.nickname].length > 64) {
    error.value = '用户名和昵称均须为 1 至 64 个字符。'
    return
  }
  if (!/^[1-9][0-9]{3}$/.test(fields.grade)) {
    error.value = '请输入四位入学年份。'
    return
  }
  const password = fields.password
  fields.password = ''
  if (!validateTemporaryPassword(password)) return

  void save(async () => {
    const user = await withSession(token => createUser(token, {
      username: fields.username,
      nickname: fields.nickname,
      grade: Number(fields.grade),
      email: fields.email || undefined,
      role: superAdmin.value ? role.value : 'MEMBER',
      password,
    }))
    return `已开通账号「${user.username}」，首次登录须修改临时密码。`
  })
}

function validateTemporaryPassword(password: string) {
  if (isPasswordInputValid(password) && [...password].length >= 12 && !password.includes('\u0000')) return true
  error.value = '临时密码须至少 12 个字符，UTF-8 编码最多 72 字节。'
  return false
}

function submitProfile(patch: ProfilePatch) {
  if (!target || !canEdit.value) return
  void save(async () => {
    await saveUserProfile(target.id, patch)
    return `已保存「${target.username}」的资料。`
  })
}

function submitStatus() {
  if (!target || status.value === target.status) return
  void save(async () => {
    const result = await withSession(token => updateUserStatus(token, target.id, status.value))
    const effect = result.old_status === result.new_status ? '账号已处于该状态。' : '该账号的旧会话已失效。'
    return `「${target.username}」的状态为「${statusLabels[result.new_status]}」。${effect}`
  })
}

function submitRole() {
  if (!target) return
  void save(async () => {
    const result = await withSession(token => updateUserRole(token, target.id, role.value))
    const effect = result.old_role === result.new_role ? '账号已拥有该角色。' : '该账号的旧会话已失效。'
    return `「${target.username}」的角色为「${roleLabels[result.new_role]}」。${effect}`
  })
}

async function submitReset() {
  if (!target || saving.value) return
  const password = fields.password
  fields.password = ''
  if (!validateTemporaryPassword(password)) return
  saving.value = true
  error.value = ''
  try {
    await resetUserPassword({ user_id: target.id, temp_password: password })
    if (notice.value) {
      clearFeedback()
      dialog.value?.close()
      emit('saved', `已为「${target.username}」设置临时密码。旧会话已失效，请通过可信渠道通知对方。`)
    } else {
      error.value = sessionError.value
    }
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <AttendanceDialog ref="dialog" :title="titles[action.kind]" :busy="saving" @close="emit('close')">
    <p v-if="target" class="target">目标账号 <strong>{{ target.username }}</strong>（ID {{ target.id }}）</p>

    <template v-if="action.kind === 'detail' || action.kind === 'edit'">
      <p v-if="loading" role="status">正在读取用户资料…</p>
      <div v-else-if="loadError">
        <p class="error" role="alert">{{ loadError }}</p>
        <button type="button" @click="retry++">重新读取资料</button>
      </div>
      <template v-else-if="profile">
        <UserProfileForm v-if="action.kind === 'edit' && canEdit" :profile="profile" :edit-grade="editGrade"
          :saving="saving" :error="error" @save="submitProfile" />
        <p v-else-if="action.kind === 'edit'" class="error" role="alert">你没有权限编辑该账号的资料。</p>
        <dl v-else class="details">
          <dt>昵称</dt><dd>{{ profile.nickname }}</dd>
          <dt>邮箱</dt><dd>{{ profile.email ?? '未填写' }}</dd>
          <dt>入学年份</dt><dd>{{ profile.grade }}</dd>
          <dt>角色</dt><dd>{{ roleLabels[profile.role] }}</dd>
          <dt>状态</dt><dd>{{ statusLabels[profile.status] }}</dd>
          <dt>队伍 ID</dt><dd>{{ profile.team_id ?? '未分配' }}</dd>
          <dt>临时密码</dt><dd>{{ profile.must_change_password ? '待修改' : '无需修改' }}</dd>
        </dl>
      </template>
    </template>

    <form v-else-if="action.kind === 'create'" @submit.prevent="submitCreate">
      <fieldset class="fields" :disabled="saving">
        <label class="field">用户名 <input v-model.trim="fields.username" name="username" required /></label>
        <label class="field">昵称 <input v-model.trim="fields.nickname" name="nickname" required /></label>
        <label class="field">
          入学年份 <input v-model.trim="fields.grade" name="grade" inputmode="numeric" maxlength="4" required />
        </label>
        <label class="field">
          邮箱（选填） <input v-model.trim="fields.email" name="email" type="email" maxlength="255" />
        </label>
        <label v-if="superAdmin" class="field">
          角色
          <select v-model="role" name="role">
            <option value="MEMBER">队员</option>
            <option value="ADMIN">管理员</option>
          </select>
        </label>
        <p v-else class="hint">新账号角色为队员。</p>
        <label class="field">
          临时密码
          <input v-model="fields.password" name="password" type="password" autocomplete="new-password" required />
        </label>
        <p class="hint">至少 12 个字符，UTF-8 编码最多 72 字节。首次登录须修改。</p>
        <p v-if="error" class="error" role="alert">{{ error }}</p>
        <button type="submit" class="submit">{{ saving ? '开户中…' : '确认开户' }}</button>
      </fieldset>
    </form>

    <form v-else-if="action.kind === 'status'" @submit.prevent="submitStatus">
      <fieldset class="fields" :disabled="saving">
        <p>当前状态为「{{ statusLabels[action.target.status] }}」。</p>
        <label class="field">
          新状态
          <select v-model="status" name="new_status">
            <option v-for="(label, value) in statusLabels" :key="value" :value="value">{{ label }}</option>
          </select>
        </label>
        <p class="hint">变更后旧会话失效。停用或退队时，账号无法登录或自动同步，历史记录仍保留。</p>
        <p v-if="error" class="error" role="alert">{{ error }}</p>
        <button type="submit" class="submit" :disabled="status === action.target.status">
          {{ saving ? '保存中…' : '确认变更状态' }}
        </button>
      </fieldset>
    </form>

    <form v-else-if="action.kind === 'role'" @submit.prevent="submitRole">
      <fieldset class="fields" :disabled="saving">
        <p>将角色从「{{ roleLabels[action.target.role] }}」调整为「{{ roleLabels[role] }}」。</p>
        <p class="hint">变更后，该账号须重新登录以使用新权限。</p>
        <p v-if="error" class="error" role="alert">{{ error }}</p>
        <button type="submit" class="submit">{{ saving ? '保存中…' : '确认调整角色' }}</button>
      </fieldset>
    </form>

    <form v-else-if="action.kind === 'reset'" @submit.prevent="submitReset">
      <fieldset class="fields" :disabled="saving">
        <label class="field">
          临时密码
          <input v-model="fields.password" name="temp_password" type="password" autocomplete="new-password" required />
        </label>
        <p class="hint">至少 12 个字符，UTF-8 编码最多 72 字节。旧会话将失效，对方下次登录须修改临时密码。</p>
        <p v-if="error" class="error" role="alert">{{ error }}</p>
        <button type="submit" class="submit">{{ saving ? '处理中…' : '设置临时密码' }}</button>
      </fieldset>
    </form>
  </AttendanceDialog>
</template>

<style scoped>
.target, .details {
  overflow-wrap: anywhere;
}

.details {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  gap: 0.65rem 1rem;
}

.details dd {
  margin: 0;
}
</style>
