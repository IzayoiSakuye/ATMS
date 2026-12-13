import { computed, inject, onScopeDispose, readonly, shallowRef, type InjectionKey } from 'vue'
import * as auth from '../api/auth.ts'
import { ApiError } from '../api/request.ts'
import { updateUser, type ProfilePatch } from '../api/users.ts'

export const authSessionKey: InjectionKey<ReturnType<typeof createAuthSession>> = Symbol('authSession')

/** 读取应用共用的内存会话。 */
export function useAuthSession() {
  const session = inject(authSessionKey)
  if (!session) throw new Error('Auth session is unavailable')
  return session
}

/** 管理应用的内存会话和认证操作。 */
export function createAuthSession() {
  const token = shallowRef('')
  const identity = shallowRef<auth.Identity>()
  const mustChangePassword = shallowRef(false)
  const busy = shallowRef(false)
  const error = shallowRef('')
  const notice = shallowRef('')
  const loginUsername = shallowRef('')
  const signedIn = computed(/** 根据当前内存中的令牌切换账号入口。 */ () => Boolean(token.value))
  const canManageUsers = computed(/** 仅使用 /auth/me 确认的角色授权后台页面。 */ () =>
    signedIn.value && !mustChangePassword.value &&
    (identity.value?.role === 'ADMIN' || identity.value?.role === 'SUPER_ADMIN'),
  )
  let expirationTimer: ReturnType<typeof setTimeout> | undefined

  /** 清空页面的上一条操作反馈。 */
  function clearFeedback() {
    error.value = ''
    notice.value = ''
  }

  /** 撤销前端会话并停止到期计时。 */
  function clearSession() {
    clearTimeout(expirationTimer)
    token.value = ''
    identity.value = undefined
    mustChangePassword.value = false
  }

  /** 回到登录页并说明会话已过期。 */
  function expireSession() {
    clearSession()
    clearFeedback()
    error.value = '登录已过期，请重新登录。'
  }

  onScopeDispose(clearSession)

  /** 同一会话的接口错误可撤销会话或重新进入首改流程。 */
  function handleSessionFailure(failure: unknown) {
    if (!(failure instanceof ApiError) || !token.value) return
    if (failure.status === 401 || failure.code === 'ACCOUNT_INACTIVE') {
      clearSession()
      error.value = auth.authErrorMessage(failure)
    } else if (failure.code === 'PASSWORD_CHANGE_REQUIRED') {
      mustChangePassword.value = true
      error.value = auth.authErrorMessage(failure)
    }
  }

  /** 使用当前有效令牌请求业务接口，隔离已结束会话的迟到响应。 */
  async function withSession<T>(operation: (accessToken: string) => Promise<T>): Promise<T> {
    const currentToken = token.value
    if (!currentToken || !identity.value || mustChangePassword.value) {
      throw new ApiError('REQUEST_ABORTED', '会话不可用于业务请求')
    }
    try {
      const data = await operation(currentToken)
      if (currentToken !== token.value || mustChangePassword.value) {
        throw new ApiError('REQUEST_ABORTED', '会话已变化')
      }
      return data
    } catch (failure) {
      if (currentToken === token.value) handleSessionFailure(failure)
      throw failure
    }
  }

  /** 保存资料，并在同一会话内使用服务端返回的完整本人资料。 */
  async function saveUserProfile(id: string, patch: ProfilePatch) {
    await withSession(async currentToken => {
      const updated = await updateUser(currentToken, id, patch)
      if (token.value === currentToken && !mustChangePassword.value && identity.value?.id === updated.id) {
        identity.value = updated
      }
    })
  }

  /** 串行执行认证操作，并处理服务端通知的会话变化。 */
  async function run(operation: () => Promise<void>) {
    if (busy.value) return
    const currentToken = token.value
    clearFeedback()
    busy.value = true
    try {
      await operation()
    } catch (failure) {
      if (currentToken && token.value !== currentToken) return
      handleSessionFailure(failure)
      error.value = auth.authErrorMessage(failure)
    } finally {
      busy.value = false
    }
  }

  /** 以服务端返回的当前身份及首改标志更新界面。 */
  async function loadIdentity() {
    if (!token.value) return
    const currentToken = token.value
    try {
      const user = await auth.getMe(currentToken)
      if (token.value !== currentToken) return
      identity.value = user
      mustChangePassword.value = user.must_change_password
    } catch (failure) {
      if (token.value !== currentToken) return
      if (failure instanceof ApiError && failure.code === 'USER_NOT_FOUND') {
        clearSession()
        error.value = '找不到当前账号，请重新登录。'
        return
      }
      throw failure
    }
  }

  /** 登录成功后读取本人信息，临时密码优先进入改密流程。 */
  async function signIn(credentials: auth.Credentials) {
    await run(/** 建立由服务端签发期限约束的会话。 */ async () => {
      const session = await auth.login(credentials)
      loginUsername.value = session.username
      const remaining = Date.parse(session.expires_at) - Date.now()
      if (remaining <= 0) {
        expireSession()
        return
      }
      token.value = session.access_token
      mustChangePassword.value = session.must_change_password
      expirationTimer = setTimeout(expireSession, remaining)
      await loadIdentity()
    })
  }

  /**
   * 注册成功后回到登录，保留账号名供登录使用。
   * @returns 注册成功时为 true，请求失败或已有操作进行中时为 false。
   */
  async function signUp(input: auth.Registration): Promise<boolean> {
    let registered = false
    await run(/** 显示注册结果，交由首页切换视图。 */ async () => {
      const user = await auth.register(input)
      loginUsername.value = user.username
      notice.value = '注册成功，请登录。'
      registered = true
    })
    return registered
  }

  /**
   * 保存新密码后清理旧令牌，要求重新登录。
   * @param data 本人原密码和新密码，首次改密时原密码为当前临时密码。
   */
  async function updatePassword(data: auth.PasswordChange) {
    await run(/** 成功时使本地会话跟随服务端令牌失效。 */ async () => {
      const currentToken = token.value
      await auth.changePassword(currentToken, data)
      if (token.value !== currentToken) return
      clearSession()
      notice.value = '密码已修改，请使用新密码登录。'
    })
  }

  /**
   * 重置目标账号的密码，当前管理员会话继续有效。
   * @param data 目标用户的字符串 ID 和为该用户设置的临时密码。
   */
  async function resetUserPassword(data: auth.PasswordReset) {
    await run(/** 只对当前会话展示服务端确认的结果。 */ async () => {
      const currentToken = token.value
      await auth.resetPassword(currentToken, data)
      if (token.value === currentToken) {
        notice.value = '临时密码已设置，请通过可信渠道通知对方。'
      }
    })
  }

  /** 请求统一退出并清理当前浏览器内存中的会话。 */
  async function signOut() {
    await run(/** 区分服务端已确认退出与仅完成本地清理。 */ async () => {
      const currentToken = token.value
      try {
        await auth.logout(currentToken)
        if (token.value === currentToken) notice.value = '已退出登录。'
      } catch (failure) {
        if (token.value !== currentToken) return
        error.value = failure instanceof ApiError && failure.status === 401
          ? auth.authErrorMessage(failure)
          : '当前页面已退出，服务端退出结果未确认。'
      } finally {
        clearSession()
      }
    })
  }

  return {
    signedIn,
    canManageUsers,
    identity: readonly(identity),
    mustChangePassword: readonly(mustChangePassword),
    busy: readonly(busy),
    error: readonly(error),
    notice: readonly(notice),
    loginUsername: readonly(loginUsername),
    clearFeedback,
    withSession,
    saveUserProfile,
    signIn,
    signUp,
    retryIdentity: /** 重试读取身份，不重新提交登录凭据。 */ () => run(loadIdentity),
    updatePassword,
    resetUserPassword,
    signOut,
  }
}
