<script setup lang="ts">
import { RouterLink } from 'vue-router'
import { getTrainingOverview } from '../api/training.ts'
import RecentContests from './training/RecentContests.vue'
import TodayTraining from './training/TodayTraining.vue'
import TrainingHistory from './training/TrainingHistory.vue'
import { useTrainingRequest } from './training/useTrainingRequest.ts'

const props = defineProps<{ userId: string }>()
const { data, loading, error, notFound, reload } = useTrainingRequest(() => props.userId, getTrainingOverview)
</script>

<template>
  <h1>{{ data ? `${data.nickname}的训练数据` : '队员训练数据' }}</h1>
  <p><RouterLink :to="{ name: 'training' }">返回训练数据</RouterLink></p>
  <p v-if="loading" role="status">正在读取队员训练数据…</p>
  <div v-else-if="error">
    <p class="error" role="alert">{{ error }}</p>
    <button v-if="!notFound" type="button" @click="reload">重试队员训练数据</button>
  </div>
  <template v-else-if="data">
    <section aria-labelledby="member-history-heading">
      <h2 id="member-history-heading">训练统计</h2>
      <TrainingHistory :overview="data" />
    </section>
    <section aria-labelledby="member-today-heading">
      <h2 id="member-today-heading">今日训练</h2>
      <TodayTraining :day="data.today" />
    </section>
    <section aria-labelledby="member-contests-heading">
      <h2 id="member-contests-heading">最近比赛</h2>
      <RecentContests :contests="data.recent_contests" />
    </section>
  </template>
</template>
