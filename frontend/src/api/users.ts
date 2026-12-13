import { authErrorMessage, type Identity, type Registration, type UserRole } from './auth.ts'
import { ApiError, request } from './request.ts'

export type UserStatus = Identity['status']
export type AssignableRole = Exclude<UserRole, 'SUPER_ADMIN'>

export interface UserFilters {
  keyword: string
  grade: string
  status: UserStatus | ''
  role: UserRole | ''
}

export interface UserPage {
  items: Identity[]
  page: number
  page_size: number
  total: number
  total_pages: number
  summary: { total: number; active: number; disabled: number; retired: number }
}

export interface ProfilePatch {
  nickname?: string
  email?: string | null
  grade?: number
}

interface StatusChange {
  user_id: string
  old_status: UserStatus
  new_status: UserStatus
}

interface RoleChange {
  user_id: string
  old_role: AssignableRole
  new_role: AssignableRole
}

async function requestUserData<T>(token: string, path: `/${string}`, options: RequestInit = {}): Promise<T> {
  const data = await request<T>(path, options, token)
  if (data == null) throw new ApiError('INVALID_RESPONSE', '成员接口响应缺少数据')
  return data
}

export function listUsers(token: string, filters: UserFilters, page: number, signal: AbortSignal) {
  const query = new URLSearchParams({ page: String(page) })
  for (const [key, value] of Object.entries(filters)) {
    if (value) query.set(key, value)
  }
  return requestUserData<UserPage>(token, `/users?${query}`, { signal })
}

export function getUser(token: string, id: string, signal: AbortSignal) {
  return requestUserData<Identity>(token, `/users/${encodeURIComponent(id)}`, { signal })
}

export function createUser(token: string, input: Registration & { role: AssignableRole }) {
  return requestUserData<Identity>(token, '/users', { method: 'POST', body: JSON.stringify(input) })
}

export function updateUser(token: string, id: string, patch: ProfilePatch) {
  return requestUserData<Identity>(token, `/users/${encodeURIComponent(id)}`, {
    method: 'PATCH',
    body: JSON.stringify(patch),
  })
}

export function updateUserStatus(token: string, id: string, status: UserStatus) {
  return requestUserData<StatusChange>(token, `/users/${encodeURIComponent(id)}/status`, {
    method: 'PATCH',
    body: JSON.stringify({ new_status: status }),
  })
}

export function updateUserRole(token: string, id: string, role: AssignableRole) {
  return requestUserData<RoleChange>(token, `/users/${encodeURIComponent(id)}/role`, {
    method: 'PATCH',
    body: JSON.stringify({ new_role: role }),
  })
}

export function userErrorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    switch (error.code) {
      case 'INVALID_STATUS': return '请选择有效的账号状态。'
      case 'INVALID_ROLE': return '请选择允许设置的角色。'
      case 'PROTECTED_SUPER_ADMIN': return '超级管理员的角色和状态受保护。'
    }
  }
  return authErrorMessage(error)
}
