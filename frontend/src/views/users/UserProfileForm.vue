<script setup lang="ts">
import { reactive, shallowRef, useId } from 'vue'
import type { Identity } from '../../api/auth.ts'
import type { ProfilePatch } from '../../api/users.ts'

const { profile, editGrade = false } = defineProps<{
  profile: Pick<Identity, 'nickname' | 'email' | 'grade'>
  editGrade?: boolean
  saving: boolean
  error: string
}>()
const emit = defineEmits<{ save: [patch: ProfilePatch] }>()

const fields = reactive({ nickname: profile.nickname, email: profile.email ?? '', grade: String(profile.grade) })
const validation = shallowRef('')
const emailId = useId()
const emailHintId = useId()

function submit() {
  validation.value = ''
  const patch: ProfilePatch = {}
  if (fields.nickname !== profile.nickname) {
    if (!fields.nickname || [...fields.nickname].length > 64) {
      validation.value = '昵称须为 1 至 64 个字符。'
      return
    }
    patch.nickname = fields.nickname
  }
  const email = fields.email || null
  if (email !== profile.email) patch.email = email
  if (editGrade && fields.grade !== String(profile.grade)) {
    if (!/^[1-9][0-9]{3}$/.test(fields.grade)) {
      validation.value = '请输入四位入学年份。'
      return
    }
    patch.grade = Number(fields.grade)
  }
  if (!Object.keys(patch).length) {
    validation.value = '资料没有改动。'
    return
  }
  emit('save', patch)
}
</script>

<template>
  <form @submit.prevent="submit">
    <fieldset class="fields" :disabled="saving">
      <label class="field">
        昵称
        <input v-model.trim="fields.nickname" name="nickname" autocomplete="nickname" required />
      </label>
      <div class="field">
        <label :for="emailId">邮箱</label>
        <input :id="emailId" v-model.trim="fields.email" name="email" type="email" maxlength="255"
          :aria-describedby="emailHintId" />
        <span :id="emailHintId" class="hint">留空并保存可清空邮箱。</span>
      </div>
      <label v-if="editGrade" class="field">
        入学年份
        <input v-model.trim="fields.grade" name="grade" inputmode="numeric" maxlength="4" required />
      </label>
      <p v-if="validation || error" class="error" role="alert">{{ validation || error }}</p>
      <button type="submit" class="submit">{{ saving ? '保存中…' : '保存资料' }}</button>
    </fieldset>
  </form>
</template>
