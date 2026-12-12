<script setup lang="ts">
import type { TrainingDay } from '../../api/training.ts'
import { platformSolved, solvedLabel } from './presentation.ts'

defineProps<{ day: TrainingDay }>()
</script>

<template>
  <span>{{ day.statistic_date }} · AC {{ solvedLabel(day) }}</span>
  <span class="sources">{{ platformSolved(day) || '暂无 OJ 明细' }}</span>
</template>

<style scoped>
.sources {
  display: block;
  margin-top: 0.2rem;
}
</style>
