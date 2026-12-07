import { ApiError, request } from './request.ts'

export type UserRole = 'MEMBER' | 'ADMIN' | 'SUPER_ADMIN'

export interface Credentials {
  username: string
  password: string
}

export interface Registration extends Credentials {
  nickname: string
  grade: number
  email?: string
}

export interface Identity {
  id: string
  username: string
  nickname: string
  email: string | null
  grade: number
  team_id: string | null
  role: UserRole
  status: 'ACTIVE' | 'DISABLED' | 'RETIRED'
  must_change_password: boolean
  created_at: string
  updated_at: string
}

interface LoginData {
  user_id: string
  username: string
  role: UserRole
  access_token: string
  token_type: 'Bearer'
  expires_in: number
  expires_at: string
  must_change_password: boolean
}

export interface PasswordChange {
  old_password: string
  new_password: string
}

export interface PasswordReset {
  user_id: string
  temp_password: string
}

const errorMessages: Partial<Record<string, string>> = {
  INVALID_REQUEST: '请检查填写的信息。',
  INVALID_CREDENTIALS: '用户名或密码错误。',
  ACCOUNT_INACTIVE: '账号当前不可用，请联系管理员。',
  UNAUTHORIZED: '登录已失效，请重新登录。',
  TOKEN_EXPIRED: '登录已过期，请重新登录。',
  TOKEN_REVOKED: '登录已失效，请重新登录。',
  FORBIDDEN: '你没有权限执行此操作。',
  PASSWORD_CHANGE_REQUIRED: '请先修改临时密码。',
  USERNAME_ALREADY_EXISTS: '用户名已被使用。',
  EMAIL_ALREADY_EXISTS: '邮箱已被使用。',
  INVALID_PASSWORD: '密码不符合服务端规则，请检查后重试。',
  OLD_PASSWORD_INCORRECT: '原密码错误。',
  PASSWORD_UNCHANGED: '新密码必须与原密码不同。',
  USER_NOT_FOUND: '找不到指定用户。',
  PROTECTED_SUPER_ADMIN: '无法重置超级管理员的密码。',
  RATE_LIMITED: '操作过于频繁，请稍后重试。',
  INTERNAL_ERROR: '服务出现错误，请稍后重试。',
  SERVICE_UNAVAILABLE: '服务暂不可用，请稍后重试。',
  HTTP_ERROR: '请求失败，请稍后重试。',
  INVALID_RESPONSE: '服务返回了无效响应，请稍后重试。',
  REQUEST_TIMEOUT: '请求超时，请稍后重试。',
  NETWORK_ERROR: '无法连接服务，请检查网络后重试。',
}

/** 按业务错误码展示认证提示。 */
export function authErrorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.code === 'HTTP_ERROR' && error.status === 401) return '登录已失效，请重新登录。'
    if (Object.hasOwn(errorMessages, error.code)) {
      return errorMessages[error.code] ?? '操作失败，请稍后重试。'
    }
  }
  return '操作失败，请稍后重试。'
}

/**
 * 校验 BCrypt 输入上限，密码原样提交。
 * @returns 含非空白字符且原始输入的 UTF-8 编码不超过 72 字节时为 true。
 */
export function isPasswordInputValid(password: string): boolean {
  return password.trim().length > 0 && new TextEncoder().encode(password).length <= 72
}

/**
 * 创建队员账号，请求体只包含公开注册字段。
 * @param registration 队员注册资料，邮箱可省略。
 * @returns 新建队员的身份资料，注册成功后仍需登录获取令牌。
 */
export async function register({ username, password, nickname, grade, email }: Registration): Promise<Identity> {
  const data = await request<Identity>('/auth/register', {
    method: 'POST',
    body: JSON.stringify({ username, password, nickname, grade, email }),
  })
  if (!data?.id) throw new ApiError('INVALID_RESPONSE', '注册响应缺少用户 ID')
  return data
}

/**
 * 登录并取得访问令牌及会话期限。
 * @returns 登录响应，包含访问令牌、过期时间和首次改密标志。
 */
export async function login(credentials: Credentials): Promise<LoginData> {
  const data = await request<LoginData>('/auth/login', {
    method: 'POST',
    body: JSON.stringify(credentials),
  })
  if (!data?.access_token || !Number.isFinite(Date.parse(data.expires_at))) {
    throw new ApiError('INVALID_RESPONSE', '登录响应缺少有效的会话信息')
  }
  return data
}

/**
 * 从服务端读取当前令牌所对应的身份。
 * @param token 当前登录会话的原始访问令牌，首次改密前也可使用。
 */
export async function getMe(token: string): Promise<Identity> {
  const data = await request<Identity>('/auth/me', {}, token)
  if (!data?.id) throw new ApiError('INVALID_RESPONSE', '身份响应缺少用户 ID')
  return data
}

/**
 * 校验原密码并更新本人密码。
 * @param token 当前登录会话的原始访问令牌，用于确认改密人身份。
 * @param data 原密码与新密码。首次改密时，原密码为当前临时密码。
 */
export async function changePassword(token: string, data: PasswordChange): Promise<void> {
  await request<null>('/auth/password', { method: 'PATCH', body: JSON.stringify(data) }, token)
}

/**
 * 请求为指定用户设置临时密码，由服务端核验目标权限。
 * @param token 操作管理员的原始访问令牌。
 * @param data 目标用户的字符串 ID 和管理员设置的临时密码。
 */
export async function resetPassword(token: string, data: PasswordReset): Promise<void> {
  await request<null>('/auth/reset-password', { method: 'POST', body: JSON.stringify(data) }, token)
}

/** 撤销当前账号的旧令牌，成功响应为 HTTP 204。 */
export async function logout(token: string): Promise<void> {
  await request<never>('/auth/logout', { method: 'POST' }, token)
}
