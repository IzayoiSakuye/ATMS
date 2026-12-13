<script setup lang="ts">
import { reactive, shallowRef, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { listUsers, userErrorMessage, type UserFilters, type UserPage } from '../api/users.ts'
import { useAuthSession } from '../composables/useAuthSession.ts'
import AttendancePagination from './attendance/AttendancePagination.vue'
import { roleLabels, statusLabels } from './identityLabels.ts'
import { canManageOtherUser, type UserAction } from './users/userActions.ts'
import UserActionDialog from './users/UserActionDialog.vue'
import './attendance/attendance.css'

const { canManageUsers, identity, withSession, clearFeedback } = useAuthSession()
const emptyFilters: UserFilters = { keyword: '', grade: '', status: '', role: '' }
const draft = reactive<UserFilters>({ ...emptyFilters })
const filters = shallowRef<UserFilters>({ ...emptyFilters })
const filterError = shallowRef('')
const page = shallowRef(1)
const revision = shallowRef(0)
const result = shallowRef<UserPage>()
const summary = shallowRef<UserPage['summary']>()
const loading = shallowRef(false)
const error = shallowRef('')
const feedback = shallowRef('')
const action = shallowRef<UserAction>()

watch([canManageUsers, filters, page, revision], async ([allowed, query, currentPage], _, onCleanup) => {
  if (!allowed) return
  const controller = new AbortController()
  onCleanup(() => controller.abort())
  loading.value = true
  error.value = ''
  try {
    const data = await withSession(token => listUsers(token, query, currentPage, controller.signal))
    if (controller.signal.aborted) return
    summary.value = data.summary
    const lastPage = Math.max(1, data.total_pages)
    if (currentPage > lastPage) {
      page.value = lastPage
      return
    }
    result.value = data
  } catch (failure) {
    if (!controller.signal.aborted) error.value = userErrorMessage(failure)
  } finally {
    if (!controller.signal.aborted) loading.value = false
  }
}, { immediate: true })

function applyFilters() {
  filterError.value = ''
  if (draft.grade && !/^[1-9][0-9]{3}$/.test(draft.grade)) {
    filterError.value = '请输入四位入学年份，或留空查询全部年份。'
    return
  }
  page.value = 1
  filters.value = { ...draft }
}

function resetFilters() {
  Object.assign(draft, emptyFilters)
  applyFilters()
}

function openAction(next: UserAction) {
  clearFeedback()
  feedback.value = ''
  action.value = next
}

function saved(message: string) {
  feedback.value = message
  revision.value++
}
</script>

<template>
  <div v-if="canManageUsers" class="attendance">
    <h1>用户管理</h1>
    <div class="actions">
      <RouterLink :to="{ name: 'me' }" @click="clearFeedback">返回个人主页</RouterLink>
      <RouterLink :to="{ name: 'admin-attendance' }" @click="clearFeedback">考勤管理</RouterLink>
      <button type="button" class="submit" @click="openAction({ kind: 'create' })">开通账号</button>
    </div>

    <p v-if="feedback" class="notice" role="status">{{ feedback }}</p>
    <section aria-labelledby="users-heading">
      <h2 id="users-heading">用户列表</h2>
      <dl v-if="summary" class="summary" aria-label="全队汇总">
        <div><dt>全队成员</dt><dd>{{ summary.total }}</dd></div>
        <div><dt>正常</dt><dd>{{ summary.active }}</dd></div>
        <div><dt>已停用</dt><dd>{{ summary.disabled }}</dd></div>
        <div><dt>已退队</dt><dd>{{ summary.retired }}</dd></div>
      </dl>

      <form aria-label="筛选用户" @submit.prevent="applyFilters">
        <div class="filters">
          <label class="field">搜索用户名或昵称 <input v-model.trim="draft.keyword" name="keyword" /></label>
          <label class="field">
            入学年份
            <input v-model.trim="draft.grade" name="grade" inputmode="numeric" maxlength="4" />
          </label>
          <label class="field">
            状态
            <select v-model="draft.status" name="status">
              <option value="">全部状态</option>
              <option v-for="(label, value) in statusLabels" :key="value" :value="value">{{ label }}</option>
            </select>
          </label>
          <label class="field">
            角色
            <select v-model="draft.role" name="role">
              <option value="">全部角色</option>
              <option v-for="(label, value) in roleLabels" :key="value" :value="value">{{ label }}</option>
            </select>
          </label>
        </div>
        <p v-if="filterError" class="error" role="alert">{{ filterError }}</p>
        <div class="actions">
          <button type="submit">查询</button>
          <button type="button" @click="resetFilters">清除筛选</button>
        </div>
      </form>

      <p v-if="loading" role="status">正在读取用户列表…</p>
      <div v-else-if="error">
        <p class="error" role="alert">{{ error }}</p>
        <button type="button" @click="revision++">重新读取列表</button>
      </div>
      <template v-else-if="result">
        <p v-if="!result.items.length" class="hint">没有符合条件的用户。</p>
        <template v-else>
          <p class="hint">符合条件的用户共 {{ result.total }} 人</p>
          <div class="table-scroll" role="region" aria-labelledby="users-heading" tabindex="0">
            <table>
              <thead>
                <tr>
                  <th scope="col">用户 ID</th>
                  <th scope="col">用户名</th>
                  <th scope="col">昵称</th>
                  <th scope="col">入学年份</th>
                  <th scope="col">角色</th>
                  <th scope="col">状态</th>
                  <th scope="col">操作</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="user in result.items" :key="user.id">
                  <td>{{ user.id }}</td>
                  <th scope="row">{{ user.username }}</th>
                  <td>{{ user.nickname }}</td>
                  <td>{{ user.grade }}</td>
                  <td>{{ roleLabels[user.role] }}</td>
                  <td>{{ statusLabels[user.status] }}</td>
                  <td>
                    <div class="row-actions" role="group" :aria-label="`${user.username}的账号操作`">
                      <button type="button" @click="openAction({ kind: 'detail', target: user })">详情</button>
                      <button v-if="user.id === identity?.id || canManageOtherUser(identity, user)" type="button"
                        @click="openAction({ kind: 'edit', target: user })">编辑资料</button>
                      <template v-if="canManageOtherUser(identity, user)">
                        <button type="button" @click="openAction({ kind: 'status', target: user })">变更状态</button>
                        <button v-if="identity?.role === 'SUPER_ADMIN'" type="button"
                          @click="openAction({ kind: 'role', target: user })">调整角色</button>
                        <button type="button" @click="openAction({ kind: 'reset', target: user })">重置临时密码</button>
                      </template>
                    </div>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </template>
      </template>

      <AttendancePagination v-if="result && !error" v-model="page" :pages="result.total_pages" :loading="loading" />
    </section>

    <UserActionDialog v-if="action" :action="action" @close="action = undefined" @saved="saved" />
  </div>
</template>

<style scoped>
.summary, .filters {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 8rem), 1fr));
  gap: 0.75rem;
}

.summary > div {
  padding: 0.6rem;
  background: var(--canvas);
  border-radius: 0.5rem;
}

.summary dd {
  margin: 0.25rem 0 0;
  font-weight: 650;
}

.table-scroll {
  overflow-x: auto;
}

table {
  width: 100%;
  border-collapse: collapse;
}

th, td {
  padding: 0.6rem;
  border-bottom: 1px solid var(--line);
  text-align: start;
  overflow-wrap: anywhere;
}

thead {
  background: var(--canvas);
  white-space: nowrap;
}

.row-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 0.35rem;
  min-width: 10.5rem;
}

.row-actions button {
  padding-inline: 0.5rem;
}
</style>
