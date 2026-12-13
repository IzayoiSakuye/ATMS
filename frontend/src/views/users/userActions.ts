import type { Identity } from '../../api/auth.ts'

export type UserAction =
  | { kind: 'create' }
  | { kind: 'detail' | 'edit' | 'status' | 'role' | 'reset'; target: Identity }

/** 仅用于显示他人的管理入口，写入权限由服务端按当前身份复核。 */
export function canManageOtherUser(actor: Identity | undefined, target: Identity): boolean {
  return !!actor && actor.id !== target.id && (
    (actor.role === 'ADMIN' && target.role === 'MEMBER') ||
    (actor.role === 'SUPER_ADMIN' && target.role !== 'SUPER_ADMIN')
  )
}
