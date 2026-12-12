<script setup lang="ts">
import { useTemplateRef, watch } from 'vue'
import { RouterLink, RouterView, useRoute } from 'vue-router'
import { useAuthSession } from './composables/useAuthSession.ts'

const { error, notice, identity, mustChangePassword } = useAuthSession()
const route = useRoute()
const main = useTemplateRef('main')

watch(
  /** 页面内容切换后将焦点移至主区域。 */
  () => route.name,
  /** 让键盘用户从当前页面的开头继续导航。 */
  () => main.value?.focus(),
  { flush: 'post' },
)
</script>

<template>
  <main ref="main" class="auth-shell" tabindex="-1">
    <div class="card" :class="{ 'card--workspace': route.meta.requiresAuth }">
      <p class="system-name">ACM 集训队管理系统</p>
      <nav v-if="identity && !mustChangePassword" class="workspace-nav" aria-label="主导航">
        <RouterLink :to="{ name: 'me' }">个人主页</RouterLink>
        <RouterLink :to="{ name: 'attendance' }">我的考勤</RouterLink>
        <RouterLink :to="{ name: 'training' }">训练数据</RouterLink>
      </nav>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <p v-if="notice" class="notice" role="status">{{ notice }}</p>
      <RouterView />
    </div>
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
  grid-template-columns: minmax(0, 1fr);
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

.auth-shell .card--workspace {
  width: min(100%, 46rem);
}

.auth-shell .workspace-nav {
  display: flex;
  flex-wrap: wrap;
  gap: 0.4rem 1rem;
  margin-top: 0.75rem;
  padding-bottom: 0.65rem;
  border-bottom: 1px solid #d9e1ee;
}

.workspace-nav .router-link-exact-active {
  font-weight: 650;
  text-underline-offset: 0.25rem;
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
.auth-shell button,
.auth-shell .actions a {
  box-sizing: border-box;
  min-width: 0;
  min-height: 2.75rem;
  padding: 0.45rem 0.75rem;
  border: 1px solid #c7d2e3;
  border-radius: 0.5rem;
  font: inherit;
}

.auth-shell .field input,
.auth-shell button,
.auth-shell .actions a {
  color: #253955;
  background: #f2f5fa;
}

.auth-shell .actions a {
  display: inline-flex;
  align-items: center;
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
