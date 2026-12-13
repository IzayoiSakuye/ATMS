<script setup lang="ts">
import { getTrainingOverview } from '../api/training.ts'
import { useAuthSession } from '../composables/useAuthSession.ts'
import PlatformRankingPanel from './training/PlatformRankingPanel.vue'
import RankingPanel from './training/RankingPanel.vue'
import RecentContests from './training/RecentContests.vue'
import TodayTraining from './training/TodayTraining.vue'
import TrendsPanel from './training/TrendsPanel.vue'
import WeeklyReportPanel from './training/WeeklyReportPanel.vue'
import { useTrainingRequest } from './training/useTrainingRequest.ts'

const { canManageUsers, identity } = useAuthSession()
const { data, loading, error, reload } = useTrainingRequest(() => identity.value?.id, getTrainingOverview)
</script>

<template>
  <h1>训练数据</h1>
  <section aria-labelledby="today-training-heading">
    <h2 id="today-training-heading">我的今日训练</h2>
    <p v-if="loading" role="status">正在读取我的训练数据…</p>
    <div v-else-if="error">
      <p class="error" role="alert">{{ error }}</p>
      <button type="button" @click="reload">重试我的训练数据</button>
    </div>
    <TodayTraining v-else-if="data" :day="data.today" />
  </section>
  <section aria-labelledby="recent-contests-heading">
    <h2 id="recent-contests-heading">我的最近比赛</h2>
    <p v-if="loading" class="hint">正在读取比赛记录…</p>
    <p v-else-if="error" class="hint">比赛记录读取失败，请重试我的训练数据。</p>
    <RecentContests v-else-if="data" :contests="data.recent_contests" />
  </section>
  <section aria-labelledby="team-training-heading">
    <h2 id="team-training-heading">全组对比</h2>
    <RankingPanel />
    <TrendsPanel />
    <PlatformRankingPanel v-if="canManageUsers && identity?.status === 'ACTIVE'" :key="identity.id" />
  </section>
  <WeeklyReportPanel v-if="canManageUsers && identity?.status === 'ACTIVE'" :key="identity.id" />
</template>
