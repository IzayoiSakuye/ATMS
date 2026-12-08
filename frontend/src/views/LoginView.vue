<script setup lang="ts">
import { shallowRef } from 'vue'
import { RouterLink } from 'vue-router'
import { isPasswordInputValid } from '../api/auth.ts'
import { useAuthSession } from '../composables/useAuthSession.ts'

const { busy, loginUsername, clearFeedback, signIn } = useAuthSession()
const username = shallowRef(loginUsername.value)
const password = shallowRef('')
const error = shallowRef('')

/** 校验登录输入并提交，避免密码留在表单状态中。 */
function submit() {
  error.value = ''
  if (!username.value.trim() || [...username.value].length > 64) {
    error.value = '请输入 1 至 64 个字符的用户名。'
    return
  }
  if (!isPasswordInputValid(password.value)) {
    error.value = '请输入密码，密码的 UTF-8 长度最多为 72 字节。'
    return
  }
  void signIn({ username: username.value, password: password.value })
  password.value = ''
}
</script>

<template>
  <h1>登录</h1>
  <form @submit.prevent="submit">
    <fieldset class="fields" :disabled="busy">
      <label class="field">
        用户名
        <input v-model="username" name="username" autocomplete="username" required />
      </label>
      <label class="field">
        密码
        <input v-model="password" name="password" type="password" autocomplete="current-password" required />
      </label>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <button class="submit" type="submit">{{ busy ? '处理中…' : '登录' }}</button>
    </fieldset>
  </form>
  <div class="actions">
    <RouterLink :to="{ name: 'register' }" @click="clearFeedback">注册账号</RouterLink>
  </div>
  <p class="hint">忘记密码？请联系管理员重置。</p>
</template>
