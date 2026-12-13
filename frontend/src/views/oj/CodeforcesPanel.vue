<script setup lang="ts">
import { shallowRef, watch } from 'vue'
import { RouterLink } from 'vue-router'
import type { SyncStatus } from '../../api/oj.ts'
import { displayTime } from '../attendance/dates.ts'
import { useCodeforcesAccount } from './useCodeforcesAccount.ts'

const { userId, mode } = defineProps<{ userId: string; mode: 'binding' | 'sync' }>()
const emit = defineEmits<{ trainingUpdated: [] }>()
const {
  platform, account, sync, snapshot, syncStatus, syncActive, error, statusError, statisticsError,
  pendingAction, refresh, bind, startSync, unbind,
} = useCodeforcesAccount(userId)

watch(() => sync.value?.sync_status === 'SUCCESS' ? sync.value.updated_at : undefined, (publishedAt, previous) => {
  if (publishedAt && publishedAt !== previous) emit('trainingUpdated')
})

const handle = shallowRef('')
const inputError = shallowRef('')
const statusLabels: Record<SyncStatus, string> = {
  PENDING: '待同步',
  RUNNING: '同步中',
  SUCCESS: '同步成功',
  FAILED: '同步失败',
}

async function submitBinding() {
  const identifier = handle.value.trim()
  inputError.value = ''
  if (!identifier || [...identifier].length > 128 || /[\s\p{Control}:;\/\\]/u.test(identifier)) {
    inputError.value = '请输入 1–128 个字符的单个 Handle。'
    return
  }
  await bind(identifier)
  if (account.value) handle.value = ''
}

function confirmUnbind() {
  if (account.value && window.confirm(`解除与 ${account.value.oj_username} 的绑定？重新绑定后将从新绑定生效时开始归集。`)) {
    void unbind()
  }
}
</script>

<template>
  <section id="codeforces" class="codeforces" aria-labelledby="codeforces-heading">
    <div class="heading">
      <h2 id="codeforces-heading" tabindex="-1">{{ mode === 'sync' ? 'Codeforces 同步' : platform?.display_name ?? 'Codeforces' }}</h2>
      <button type="button" :disabled="!!pendingAction" @click="refresh">刷新数据</button>
    </div>

    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <p v-if="account === undefined && !error" class="hint" role="status">正在读取绑定…</p>

    <template v-if="account">
      <dl class="details">
        <dt>Handle</dt><dd>{{ account.oj_username }}</dd>
        <dt>当前 Rating</dt><dd>{{ account.current_rating ?? '暂无' }}</dd>
        <dt>最高 Rating</dt><dd>{{ account.max_rating ?? '暂无' }}</dd>
        <dt>同步状态</dt>
        <dd role="status">
          {{ syncStatus ? statusLabels[syncStatus] : '' }}
          <template v-if="syncStatus === 'FAILED' && sync?.last_error_message">
            · {{ sync.last_error_message }}
          </template>
        </dd>
        <dt>绑定记录更新时间</dt>
        <dd>
          <time :datetime="sync?.updated_at ?? account.updated_at">
            {{ displayTime(sync?.updated_at ?? account.updated_at) }}（上海时间）
          </time>
        </dd>
      </dl>
      <p v-if="statusError" class="error" role="alert">同步状态读取失败。{{ statusError }}</p>

      <h3>已发布的日终统计</h3>
      <p v-if="statisticsError" class="error" role="alert">统计读取失败。{{ statisticsError }}</p>
      <template v-if="snapshot">
        <p class="hint">统计日期 <time :datetime="snapshot.statistic_date">{{ snapshot.statistic_date }}</time>（上海时间）</p>
        <dl class="details">
          <dt>累计过题数</dt><dd>{{ snapshot.total_solved ?? '覆盖不足' }}</dd>
          <dt>累计提交数</dt><dd>{{ snapshot.total_submissions ?? '覆盖不足' }}</dd>
        </dl>
        <p v-if="!snapshot.data_complete" class="hint">该快照的数据覆盖不足，已确认的指标仍可查看。</p>
        <p v-if="syncStatus === 'FAILED'" class="hint">当前显示上一份已发布的统计。</p>
      </template>
      <p v-else-if="snapshot === null" class="hint">暂无已发布的日终统计。</p>
      <p v-else-if="pendingAction" class="hint" role="status">正在读取日终统计…</p>

      <div class="actions">
        <button v-if="mode === 'sync'" class="submit" type="button" :disabled="!!pendingAction || syncActive" @click="startSync">
          {{ pendingAction === 'sync' ? '正在请求同步…' : '手动同步' }}
        </button>
        <button v-else type="button" :disabled="!!pendingAction" @click="confirmUnbind">
          {{ pendingAction === 'unbind' ? '正在解绑…' : '解绑' }}
        </button>
      </div>
    </template>

    <template v-else-if="account === null">
      <p class="hint">未绑定 Codeforces 账号。</p>
      <p v-if="mode === 'sync'" class="hint">
        <RouterLink :to="{ name: 'me', hash: '#codeforces' }">前往个人页绑定</RouterLink>
        后可同步训练数据或获取指定日期的日报。
      </p>
      <form v-else-if="platform" class="binding" @submit.prevent="submitBinding">
        <fieldset class="fields" :disabled="!!pendingAction">
          <label class="field">
            Codeforces {{ platform.identifier_label }}
            <input v-model="handle" name="codeforces_handle" type="text" autocomplete="off" spellcheck="false"
              :aria-invalid="!!inputError" :aria-describedby="inputError ? 'codeforces-input-error' : undefined"
              required @input="inputError = ''" />
          </label>
          <p v-if="inputError" id="codeforces-input-error" class="error" role="alert">{{ inputError }}</p>
          <button class="submit" type="submit">{{ pendingAction === 'bind' ? '正在绑定…' : '绑定账号' }}</button>
        </fieldset>
      </form>
      <p v-else-if="platform === null" class="hint">当前服务未开放 Codeforces 绑定。</p>
    </template>
  </section>
  <slot :binding="account" :refresh-binding="refresh" :sync-active="syncActive" />
</template>

<style scoped>
.heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
  flex-wrap: wrap;
}

.heading h2 {
  margin: 0;
}

.details {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  gap: 0.65rem 1rem;
  overflow-wrap: anywhere;
}

.details dt {
  color: var(--muted);
}

.details dd {
  margin: 0;
}

.binding {
  max-width: 25rem;
}
</style>
