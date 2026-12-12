<script setup lang="ts">
import { shallowRef } from 'vue'
import { RouterLink } from 'vue-router'
import { isPasswordInputValid, type Identity } from '../api/auth.ts'
import { useAuthSession } from '../composables/useAuthSession.ts'
import { roleLabels, statusLabels } from './identityLabels.ts'

const { canManageUsers, identity, busy, resetUserPassword, clearFeedback } = useAuthSession()

const users: readonly Pick<Identity, 'id' | 'username' | 'nickname' | 'grade' | 'role' | 'status'>[] = []
const tempPassword = shallowRef('')
const targetId = shallowRef('')
const error = shallowRef('')

/** 保留字符串用户 ID 的精度，由服务端确认目标账号及权限。 */
function submitReset() {
  error.value = ''
  if (!canManageUsers.value) return
  if (!/^[1-9][0-9]*$/.test(targetId.value)) {
    error.value = '请输入有效的用户 ID。'
    return
  }
  if (targetId.value === identity.value?.id) {
    error.value = '请通过「修改密码」更新本人密码。'
    return
  }
  if (!isPasswordInputValid(tempPassword.value)) {
    error.value = '请输入临时密码，密码的 UTF-8 长度最多为 72 字节。'
    return
  }
  void resetUserPassword({ user_id: targetId.value, temp_password: tempPassword.value })
  tempPassword.value = ''
}
</script>

<template>
  <div v-if="canManageUsers">
    <h1>用户管理</h1>
    <div class="actions">
      <RouterLink :to="{ name: 'me' }" @click="clearFeedback">返回个人主页</RouterLink>
      <RouterLink :to="{ name: 'admin-attendance' }" @click="clearFeedback">考勤管理</RouterLink>
    </div>

    <section aria-labelledby="users-heading">
      <h2 id="users-heading">用户列表</h2>
      <div class="table-scroll" role="region" aria-labelledby="users-heading" tabindex="0">
        <table>
          <thead>
            <tr>
              <th scope="col">用户 ID</th>
              <th scope="col">用户名</th>
              <th scope="col">昵称</th>
              <th scope="col">入学年份</th>
              <th scope="col">角色</th>
              <th scope="col">状态</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="user in users" :key="user.id">
              <td>{{ user.id }}</td>
              <td>{{ user.username }}</td>
              <td>{{ user.nickname }}</td>
              <td>{{ user.grade }}</td>
              <td>{{ roleLabels[user.role] }}</td>
              <td>{{ statusLabels[user.status] }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-if="!users.length" class="hint">用户列表尚未接入，暂无用户可显示。</p>
    </section>

    <section class="reset-form" aria-labelledby="reset-heading">
      <h2 id="reset-heading">重置临时密码</h2>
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
    </section>
  </div>
</template>

<style scoped>
.table-scroll {
  overflow-x: auto;
}

table {
  width: 100%;
  border-collapse: collapse;
}

th,
td {
  padding: 0.6rem;
  border-bottom: 1px solid #d9e1ee;
  text-align: start;
  overflow-wrap: anywhere;
}

th {
  background: #f2f5fa;
  white-space: nowrap;
}

.reset-form {
  margin-top: 1.5rem;
  max-width: 25rem;
}
</style>
