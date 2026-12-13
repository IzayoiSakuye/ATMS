import { watch } from 'vue'
import { createRouter, createWebHistory, type RouteLocationNormalized } from 'vue-router'
import type { createAuthSession } from './composables/useAuthSession.ts'
import AccountView from './views/AccountView.vue'
import AdminAttendanceView from './views/AdminAttendanceView.vue'
import AdminUsersView from './views/AdminUsersView.vue'
import AttendanceView from './views/AttendanceView.vue'
import LoginView from './views/LoginView.vue'
import MemberTrainingView from './views/MemberTrainingView.vue'
import RegisterView from './views/RegisterView.vue'
import TrainingEntryView from './views/TrainingEntryView.vue'
import TrainingView from './views/TrainingView.vue'

/** 将 URL 和会话状态统一纳入页面访问判断。 */
export function createAppRouter(session: ReturnType<typeof createAuthSession>) {
  const router = createRouter({
    history: createWebHistory(),
    routes: [
      { path: '/login', name: 'login', component: LoginView },
      { path: '/register', name: 'register', component: RegisterView },
      { path: '/me', name: 'me', component: AccountView, meta: { requiresAuth: true } },
      {
        path: '/attendance',
        name: 'attendance',
        component: AttendanceView,
        meta: { requiresAuth: true, requiresIdentity: true },
      },
      {
        path: '/training',
        name: 'training',
        component: TrainingView,
        meta: { requiresAuth: true, requiresIdentity: true },
      },
      {
        path: '/entry',
        name: 'entry',
        component: TrainingEntryView,
        meta: { requiresAuth: true, requiresIdentity: true },
      },
      {
        path: '/training/members/:userId(\\d+)',
        name: 'member-training',
        component: MemberTrainingView,
        props: true,
        meta: { requiresAuth: true, requiresIdentity: true },
      },
      {
        path: '/admin/users',
        name: 'admin-users',
        component: AdminUsersView,
        meta: { requiresAuth: true, requiresAdmin: true },
      },
      {
        path: '/admin/attendance',
        name: 'admin-attendance',
        component: AdminAttendanceView,
        meta: { requiresAuth: true, requiresAdmin: true },
      },
      { path: '/:pathMatch(.*)*', redirect: { name: 'login' } },
    ],
  })

  /** 返回当前会话可访问的入口，供导航守卫和会话变化共同使用。 */
  function redirectFor(route: RouteLocationNormalized) {
    if (!route.meta.requiresAuth) return session.signedIn.value ? { name: 'me' } : undefined
    if (!session.signedIn.value) return { name: 'login' }
    if (route.meta.requiresIdentity && (!session.identity.value || session.mustChangePassword.value)) {
      return { name: 'me' }
    }
    if (route.meta.requiresAdmin && !session.canManageUsers.value) return { name: 'me' }
  }

  router.beforeEach(/** 拦截地址栏、链接及浏览器历史触发的导航。 */ (to) => {
    const redirect = redirectFor(to)
    if (redirect) return { ...redirect, replace: true }
  })

  watch([session.signedIn, session.canManageUsers, session.identity, session.mustChangePassword], /** 会话变化时让当前地址重新匹配权限。 */ () => {
    const redirect = redirectFor(router.currentRoute.value)
    if (redirect) void router.replace(redirect)
  })

  return router
}
