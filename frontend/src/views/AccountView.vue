<script setup lang="ts">
import { shallowRef } from 'vue'
import { RouterLink } from 'vue-router'
import { isPasswordInputValid } from '../api/auth.ts'
import { userErrorMessage, type ProfilePatch } from '../api/users.ts'
import { useAuthSession } from '../composables/useAuthSession.ts'
import { roleLabels, statusLabels } from './identityLabels.ts'
import CodeforcesPanel from './oj/CodeforcesPanel.vue'
import ContestReportsPanel from './oj/ContestReportsPanel.vue'
import DailyReportsPanel from './oj/DailyReportsPanel.vue'
import PersonalTraining from './training/PersonalTraining.vue'
import UserProfileForm from './users/UserProfileForm.vue'

const {
  identity, busy, mustChangePassword, canManageUsers, retryIdentity, updatePassword, signOut, clearFeedback, saveUserProfile,
} = useAuthSession()

const trainingRevision = shallowRef(0)
const editingProfile = shallowRef(false)
const savingProfile = shallowRef(false)
const profileError = shallowRef('')
const profileNotice = shallowRef('')
const changingPassword = shallowRef(false)
const oldPassword = shallowRef('')
const newPassword = shallowRef('')
const error = shallowRef('')

function showProfileForm(visible: boolean) {
  editingProfile.value = visible
  profileError.value = ''
  profileNotice.value = ''
  clearFeedback()
}

async function submitProfile(patch: ProfilePatch) {
  if (!identity.value || savingProfile.value) return
  savingProfile.value = true
  profileError.value = ''
  try {
    await saveUserProfile(identity.value.id, patch)
    editingProfile.value = false
    profileNotice.value = '个人资料已更新。'
  } catch (failure) {
    profileError.value = userErrorMessage(failure)
  } finally {
    savingProfile.value = false
  }
}

/** 打开或关闭本人改密表单并清理输入。 */
function showPasswordForm(visible: boolean) {
  if (visible) showProfileForm(false)
  changingPassword.value = visible
  oldPassword.value = ''
  newPassword.value = ''
  error.value = ''
  clearFeedback()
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
  void updatePassword({ old_password: oldPassword.value, new_password: newPassword.value })
  oldPassword.value = ''
  newPassword.value = ''
}
</script>

<template>
  <h1>个人主页</h1>

  <section v-if="!changingPassword && !mustChangePassword" aria-labelledby="identity-heading">
    <h2 id="identity-heading">个人身份</h2>
    <dl v-if="identity" class="identity">
      <dt>昵称</dt><dd>{{ identity.nickname }}</dd>
      <dt>用户名</dt><dd>{{ identity.username }}</dd>
      <dt>用户 ID</dt><dd>{{ identity.id }}</dd>
      <dt>角色</dt><dd>{{ roleLabels[identity.role] }}</dd>
      <dt>账号状态</dt><dd>{{ statusLabels[identity.status] }}</dd>
      <dt>入学年份</dt><dd>{{ identity.grade }}</dd>
      <dt>邮箱</dt><dd>{{ identity.email || '未填写' }}</dd>
      <dt>队伍 ID</dt><dd>{{ identity.team_id ?? '未分配' }}</dd>
    </dl>
    <p v-else-if="busy" role="status">正在读取身份…</p>
    <button v-else type="button" @click="retryIdentity">重新读取身份</button>

    <p v-if="profileNotice" class="notice" role="status">{{ profileNotice }}</p>
    <UserProfileForm v-if="identity && editingProfile" :profile="identity" :saving="savingProfile"
      :error="profileError" @save="submitProfile" />
    <div v-if="identity" class="actions">
      <button type="button" :disabled="busy || savingProfile" @click="showProfileForm(!editingProfile)">
        {{ editingProfile ? '取消编辑' : '编辑个人资料' }}
      </button>
    </div>
  </section>

  <PersonalTraining v-if="identity && !changingPassword && !mustChangePassword" :user-id="identity.id"
    :revision="trainingRevision" />

  <section v-if="identity && !changingPassword && !mustChangePassword" aria-labelledby="records-heading">
    <h2 id="records-heading">个人记录</h2>
    <dl class="identity">
      <dt>出勤</dt><dd><RouterLink :to="{ name: 'attendance' }" @click="clearFeedback">我的考勤</RouterLink></dd>
    </dl>
    <CodeforcesPanel :key="identity.id" :user-id="identity.id" v-slot="{ binding, refreshBinding }"
      @training-updated="trainingRevision++">
      <DailyReportsPanel :user-id="identity.id" :binding="binding" @refresh-binding="refreshBinding"
        @training-updated="trainingRevision++" />
    </CodeforcesPanel>
    <ContestReportsPanel :key="identity.id" />
  </section>

  <section v-if="changingPassword || mustChangePassword" aria-labelledby="password-heading">
    <h2 id="password-heading">{{ mustChangePassword ? '修改临时密码' : '修改密码' }}</h2>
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
  </section>

  <div class="actions">
    <button v-if="identity && !changingPassword && !mustChangePassword" type="button" :disabled="busy || savingProfile"
      @click="showPasswordForm(true)">
      修改密码
    </button>
    <RouterLink v-if="canManageUsers && !changingPassword" :to="{ name: 'admin-users' }" @click="clearFeedback">
      进入后台
    </RouterLink>
    <button v-if="changingPassword && !mustChangePassword" type="button" :disabled="busy"
      @click="showPasswordForm(false)">
      返回个人资料
    </button>
    <button type="button" :disabled="busy" @click="signOut">退出登录</button>
  </div>
</template>

<style scoped>
form {
  max-width: 25rem;
}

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
