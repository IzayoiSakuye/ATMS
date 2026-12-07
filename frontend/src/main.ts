import { createApp, effectScope } from 'vue'
import App from './App.vue'
import { authSessionKey, createAuthSession } from './composables/useAuthSession.ts'
import { createAppRouter } from './router.ts'

const scope = effectScope()

scope.run(/** 将内存会话和路由守卫的生命周期绑定到应用。 */ () => {
  const session = createAuthSession()
  const router = createAppRouter(session)
  const app = createApp(App)

  app.provide(authSessionKey, session)
  app.use(router)
  app.onUnmount(/** 应用卸载时清除会话与到期计时器。 */ () => scope.stop())
  void router.isReady().then(/** 等首次直达地址的守卫完成再渲染页面。 */ () => app.mount('#app'))
})
