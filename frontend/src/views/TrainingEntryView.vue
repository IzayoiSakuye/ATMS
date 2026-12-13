<script setup lang="ts">
import { shallowRef, watch } from 'vue'
import { useAuthSession } from '../composables/useAuthSession.ts'
import CodeforcesPanel from './oj/CodeforcesPanel.vue'
import ContestReportsPanel from './oj/ContestReportsPanel.vue'
import DailyReportsPanel from './oj/DailyReportsPanel.vue'

const { identity } = useAuthSession()
const syncRevision = shallowRef(0)

watch(() => identity.value?.id, () => { syncRevision.value = 0 })
</script>

<template>
  <h1>训练录入</h1>
  <template v-if="identity">
    <CodeforcesPanel :key="identity.id" :user-id="identity.id" mode="sync"
      v-slot="{ binding, refreshBinding, syncActive }" @training-updated="syncRevision++">
      <DailyReportsPanel :user-id="identity.id" :binding="binding"
        :sync-active="syncActive" :sync-revision="syncRevision"
        @refresh-binding="refreshBinding" />
    </CodeforcesPanel>
    <ContestReportsPanel :key="identity.id" />
  </template>
</template>
