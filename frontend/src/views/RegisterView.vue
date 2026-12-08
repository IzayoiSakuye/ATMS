<script setup lang="ts">
import { reactive, shallowRef } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { isPasswordInputValid } from '../api/auth.ts'
import { useAuthSession } from '../composables/useAuthSession.ts'

const router = useRouter()
const { busy, clearFeedback, signUp } = useAuthSession()
const fields = reactive({ username: '', nickname: '', grade: '', email: '', password: '' })
const error = shallowRef('')

/** 提交公开注册字段，成功后返回登录。 */
async function submit() {
  error.value = ''
  if (!fields.username || [...fields.username].length > 64 ||
      !fields.nickname || [...fields.nickname].length > 64) {
    error.value = '用户名和昵称均须为 1 至 64 个字符。'
    return
  }
  if (!/^[1-9][0-9]{3}$/.test(fields.grade)) {
    error.value = '请输入四位入学年份。'
    return
  }
  if (!isPasswordInputValid(fields.password)) {
    error.value = '请输入密码，密码的 UTF-8 长度最多为 72 字节。'
    return
  }
  const registration = signUp({
    username: fields.username,
    nickname: fields.nickname,
    grade: Number(fields.grade),
    email: fields.email || undefined,
    password: fields.password,
  })
  fields.password = ''
  if (await registration) await router.replace({ name: 'login' })
}
</script>

<template>
  <h1>注册队员账号</h1>
  <form @submit.prevent="submit">
    <fieldset class="fields" :disabled="busy">
      <label class="field">
        用户名
        <input v-model.trim="fields.username" name="username" autocomplete="username" required />
      </label>
      <label class="field">
        昵称
        <input v-model.trim="fields.nickname" name="nickname" autocomplete="nickname" required />
      </label>
      <label class="field">
        入学年份
        <input v-model.trim="fields.grade" name="grade" inputmode="numeric" maxlength="4" required />
      </label>
      <label class="field">
        邮箱（选填）
        <input v-model.trim="fields.email" name="email" type="email" autocomplete="email" maxlength="255" />
      </label>
      <label class="field">
        密码
        <input v-model="fields.password" name="password" type="password" autocomplete="new-password"
          aria-describedby="registration-password-hint" required />
        <span id="registration-password-hint" class="hint">建议至少 12 个字符，UTF-8 编码最多 72 字节。</span>
      </label>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <button class="submit" type="submit">{{ busy ? '注册中…' : '注册' }}</button>
    </fieldset>
  </form>
  <div class="actions">
    <RouterLink :to="{ name: 'login' }" @click="clearFeedback">返回登录</RouterLink>
  </div>
</template>
