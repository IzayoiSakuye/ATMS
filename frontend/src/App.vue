<script setup lang="ts">
import { shallowRef } from 'vue'
import type { Registration } from './api/auth.ts'
import { useAuthSession } from './composables/useAuthSession.ts'
import AccountView from './views/AccountView.vue'
import LoginView from './views/LoginView.vue'
import RegisterView from './views/RegisterView.vue'

const {
  signedIn, identity, mustChangePassword, busy, error, notice, loginUsername, clearFeedback,
  signIn, signUp, retryIdentity, updatePassword, resetUserPassword, signOut,
} = useAuthSession()

const registering = shallowRef(false)

/** 切换公开视图时清理上一页反馈。 */
function showRegistration(show: boolean) {
  clearFeedback()
  registering.value = show
}

/** 注册成功时切回登录并保留成功提示。 */
async function submitRegistration(input: Registration) {
  if (await signUp(input)) registering.value = false
}
</script>

<template>
  <main class="auth-shell">
    <section class="card" aria-label="ATMS 认证">
      <p class="system-name">ACM 集训队管理系统</p>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <p v-if="notice" class="notice" role="status">{{ notice }}</p>
      <AccountView
        v-if="signedIn"
        :identity="identity"
        :busy="busy"
        :must-change-password="mustChangePassword"
        @change-password="updatePassword"
        @reset-password="resetUserPassword"
        @retry-identity="retryIdentity"
        @logout="signOut"
        @clear-feedback="clearFeedback"
      />
      <RegisterView v-else-if="registering" :busy="busy" @register="submitRegistration" @login="showRegistration(false)" />
      <LoginView v-else :busy="busy" :initial-username="loginUsername" @login="signIn" @register="showRegistration(true)" />
    </section>
  </main>
</template>

<style>
:root {
  font-family: system-ui, sans-serif;
  color: #16213a;
  background: #f2f5fa;
}

body {
  margin: 0;
}

.auth-shell {
  box-sizing: border-box;
  display: grid;
  place-items: center;
  min-height: 100dvh;
  padding: 1rem;
}

.auth-shell .card {
  box-sizing: border-box;
  width: min(100%, 25rem);
  padding: clamp(1.25rem, 6vw, 2rem);
  border: 1px solid #d9e1ee;
  border-radius: 1rem;
  background: #fff;
}

.auth-shell h1 {
  margin: 0.5rem 0 1rem;
  font-size: 1.625rem;
}

.auth-shell .system-name,
.auth-shell .hint {
  color: #455572;
  font-size: 0.9rem;
  margin: 0;
}

.auth-shell p.hint {
  margin: 0.75rem 0;
}

.auth-shell .fields {
  display: grid;
  gap: 0.875rem;
  min-inline-size: 0;
  margin: 0;
  padding: 0;
  border: 0;
}

.auth-shell .field {
  display: grid;
  gap: 0.375rem;
}

.auth-shell .field input,
.auth-shell button {
  box-sizing: border-box;
  min-width: 0;
  min-height: 2.75rem;
  padding: 0.45rem 0.75rem;
  border: 1px solid #c7d2e3;
  border-radius: 0.5rem;
  font: inherit;
}

.auth-shell .field input,
.auth-shell button {
  color: #253955;
  background: #f2f5fa;
}

.auth-shell button:enabled {
  cursor: pointer;
}

.auth-shell button:disabled {
  opacity: 0.65;
}

.auth-shell .submit {
  color: #fff;
  background: #244878;
  border-color: #244878;
}

.auth-shell .actions {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
  margin-top: 1rem;
}

.auth-shell .notice,
.auth-shell .error {
  margin: 0.5rem 0;
  padding: 0.65rem;
  border-radius: 0.5rem;
}

.auth-shell .notice {
  color: #24553c;
  background: #eff8f1;
}

.auth-shell .error {
  color: #922a24;
  background: #fff1ee;
}
</style>
