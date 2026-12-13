<script setup lang="ts">
import { getTrainingOverview } from '../../api/training.ts'
import TrainingHistory from './TrainingHistory.vue'
import { useTrainingRequest } from './useTrainingRequest.ts'

const props = defineProps<{ userId: string; revision: number }>()
const { data, loading, error, reload } = useTrainingRequest(
  () => ({ userId: props.userId, revision: props.revision }),
  (token, signal, { userId }) => getTrainingOverview(token, signal, userId),
)
</script>

<template>
  <section aria-labelledby="personal-training-heading">
    <h2 id="personal-training-heading">训练统计</h2>
    <p v-if="loading" role="status">正在读取训练统计…</p>
    <div v-else-if="error">
      <p class="error" role="alert">{{ error }}</p>
      <button type="button" @click="reload">重试训练统计</button>
    </div>
    <TrainingHistory v-else-if="data" :overview="data" />
  </section>
</template>
