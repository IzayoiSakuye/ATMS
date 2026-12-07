<script setup lang="ts">
import { computed, shallowRef } from 'vue'
import { isPasswordInputValid, type Identity, type PasswordChange, type PasswordReset } from '../api/auth.ts'

const props = defineProps<{ identity?: Readonly<Identity>; busy: boolean; mustChangePassword: boolean }>()
const emit = defineEmits<{
  changePassword: [input: PasswordChange]
  resetPassword: [input: PasswordReset]
  retryIdentity: []
  logout: []
  clearFeedback: []
}>()

type Page = 'identity' | 'password' | 'reset'

const selectedPage = shallowRef<Page>('identity')
const page = computed(/** 临时密码会话优先展示本人改密。 */ () =>
  props.mustChangePassword ? 'password' : selectedPage.value,
)
const canReset = computed(/** 仅为服务端确认的管理员展示重置入口。 */ () =>
  !props.mustChangePassword && (props.identity?.role === 'ADMIN' || props.identity?.role === 'SUPER_ADMIN'),
)

const roleLabels = { MEMBER: '队员', ADMIN: '管理员', SUPER_ADMIN: '超级管理员' }
const statusLabels = { ACTIVE: '正常', DISABLED: '已停用', RETIRED: '已退队' }
const oldPassword = shallowRef('')
const newPassword = shallowRef('')
const tempPassword = shallowRef('')
const targetId = shallowRef('')
const error = shallowRef('')

/** 切换账号操作并清理上一张表单的输入和反馈。 */
function show(nextPage: Page) {
  selectedPage.value = nextPage
  oldPassword.value = ''
  newPassword.value = ''
  tempPassword.value = ''
  targetId.value = ''
  error.value = ''
  emit('clearFeedback')
}

/** 由本人提交原密码和新密码。 */
function submitPassword() {
  error.value = ''
  if (!isPasswordInputValid(oldPassword.value) || !isPasswordInputValid(newPassword.value)) {
    error.value = '请输入原密码和新密码，密码的 UTF-8 长度最多为 72 字节。'
    return
  }
  if (newPassword.value === oldPassword.value) {
    error.value = '新密码必须与原密码不同。'
    return
  }
  emit('changePassword', { old_password: oldPassword.value, new_password: newPassword.value })
  oldPassword.value = ''
  newPassword.value = ''
}

/** 保留字符串用户 ID 的精度，由服务端确认目标账号及权限。 */
function submitReset() {
  error.value = ''
  if (!canReset.value) return
  if (!/^[1-9][0-9]*$/.test(targetId.value)) {
    error.value = '请输入有效的用户 ID。'
    return
  }
  if (targetId.value === props.identity?.id) {
    error.value = '请通过「修改密码」更新本人密码。'
    return
  }
  if (!isPasswordInputValid(tempPassword.value)) {
    error.value = '请输入临时密码，密码的 UTF-8 长度最多为 72 字节。'
    return
  }
  emit('resetPassword', { user_id: targetId.value, temp_password: tempPassword.value })
  tempPassword.value = ''
}
</script>

<template>
  <h1 v-if="page === 'password'">{{ mustChangePassword ? '修改临时密码' : '修改密码' }}</h1>
  <h1 v-else-if="page === 'reset'">重置临时密码</h1>
  <h1 v-else>我的账号</h1>

  <template v-if="page === 'identity'">
    <dl v-if="identity" class="identity">
      <dt>昵称</dt><dd>{{ identity.nickname }}</dd>
      <dt>用户名</dt><dd>{{ identity.username }}</dd>
      <dt>用户 ID</dt><dd>{{ identity.id }}</dd>
      <dt>角色</dt><dd>{{ roleLabels[identity.role] }}</dd>
      <dt>账号状态</dt><dd>{{ statusLabels[identity.status] }}</dd>
      <dt>入学年份</dt><dd>{{ identity.grade }}</dd>
      <dt>邮箱</dt><dd>{{ identity.email || '未填写' }}</dd>
    </dl>
    <p v-else-if="busy" role="status">正在读取身份…</p>
    <button v-else type="button" @click="emit('retryIdentity')">重新读取身份</button>
  </template>

  <template v-if="page === 'password'">
    <p v-if="mustChangePassword" class="hint">
      {{ identity ? identity.username + '，请' : '请' }}先修改临时密码，再使用新密码登录。
    </p>
    <form @submit.prevent="submitPassword">
      <fieldset class="fields" :disabled="busy">
        <label class="field">
          {{ mustChangePassword ? '当前临时密码' : '原密码' }}
          <input v-model="oldPassword" name="old_password" type="password" autocomplete="current-password" required />
        </label>
        <label class="field">
          新密码
          <input v-model="newPassword" name="new_password" type="password" autocomplete="new-password"
            aria-describedby="new-password-hint" required />
          <span id="new-password-hint" class="hint">建议至少 12 个字符，UTF-8 编码最多 72 字节。</span>
        </label>
        <p v-if="error" class="error" role="alert">{{ error }}</p>
        <button class="submit" type="submit">{{ busy ? '处理中…' : '保存新密码' }}</button>
      </fieldset>
    </form>
  </template>

  <template v-if="page === 'reset' && canReset">
    <p class="hint">对方下次登录须修改临时密码，已有会话将失效。</p>
    <form @submit.prevent="submitReset">
      <fieldset class="fields" :disabled="busy">
        <label class="field">
          目标用户 ID
          <input v-model.trim="targetId" name="user_id" inputmode="numeric" required />
        </label>
        <label class="field">
          临时密码
          <input v-model="tempPassword" name="temp_password" type="password" autocomplete="new-password"
            aria-describedby="temp-password-hint" required />
          <span id="temp-password-hint" class="hint">建议至少 12 个字符，UTF-8 编码最多 72 字节。</span>
        </label>
        <p v-if="error" class="error" role="alert">{{ error }}</p>
        <button class="submit" type="submit">{{ busy ? '处理中…' : '设置临时密码' }}</button>
      </fieldset>
    </form>
  </template>

  <div class="actions">
    <button v-if="page === 'identity' && identity" type="button" :disabled="busy" @click="show('password')">
      修改密码
    </button>
    <button v-if="page === 'identity' && canReset" type="button" :disabled="busy" @click="show('reset')">
      重置临时密码
    </button>
    <button v-if="page !== 'identity' && !mustChangePassword" type="button" :disabled="busy" @click="show('identity')">
      返回我的账号
    </button>
    <button type="button" :disabled="busy" @click="emit('logout')">退出登录</button>
  </div>
</template>

<style scoped>
.identity {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  gap: 0.65rem 1rem;
  overflow-wrap: anywhere;
}

.identity dt {
  color: #455572;
}

.identity dd {
  margin: 0;
}
</style>
