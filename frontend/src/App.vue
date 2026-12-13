<script setup lang="ts">
import { computed, useTemplateRef, watch } from 'vue'
import { RouterLink, RouterView, useRoute } from 'vue-router'
import { useAuthSession } from './composables/useAuthSession.ts'
import './theme.css'

const { error, notice, identity, mustChangePassword } = useAuthSession()
const route = useRoute()
const main = useTemplateRef('main')
const navigation = [
  { name: 'training', label: '数据' },
  { name: 'attendance', label: '考勤' },
  { name: 'entry', label: '录入' },
  { name: 'me', label: '个人' },
]
const currentTab = computed(() => ({
  'member-training': 'training',
  'admin-users': 'me',
  'admin-attendance': 'me',
})[String(route.name)] ?? route.name)

watch(() => route.path + route.hash, () => {
  if (route.name === 'me' && route.hash === '#codeforces') {
    const bindingHeading = main.value?.querySelector<HTMLElement>('#codeforces-heading')
    if (bindingHeading) {
      bindingHeading.focus({ preventScroll: true })
      bindingHeading.scrollIntoView({ block: 'start' })
      return
    }
  }

  window.scrollTo(0, 0)
  main.value?.focus({ preventScroll: true })
}, { flush: 'post' })
</script>

<template>
  <header v-if="identity && !mustChangePassword" class="site-header">
    <div class="header-content">
      <span class="wordmark">ATMS</span>
      <nav class="workspace-nav" aria-label="主导航">
        <RouterLink v-for="{ name, label } in navigation" :key="name" :to="{ name }" custom
          v-slot="{ href, navigate }">
          <a :href="href" :class="{ 'nav-current': currentTab === name }"
            :aria-current="route.name === name ? 'page' : currentTab === name ? 'location' : undefined"
            @click="navigate">{{ label }}</a>
        </RouterLink>
      </nav>
    </div>
  </header>

  <main ref="main" class="app-main" :class="{ 'app-main--auth': !route.meta.requiresAuth || mustChangePassword }"
    tabindex="-1">
    <div class="page-content">
      <p v-if="!route.meta.requiresAuth || mustChangePassword" class="system-name">ACM 集训队管理系统</p>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <p v-if="notice" class="notice" role="status">{{ notice }}</p>
      <RouterView />
    </div>
  </main>
</template>
