<script setup lang="ts">
defineProps<{ pages: number; loading: boolean }>()
const page = defineModel<number>({ required: true })
</script>

<template>
  <nav v-if="pages > 1" aria-label="分页" class="actions">
    <button type="button" :disabled="loading || page <= 1" @click="page--">上一页</button>
    <span class="attendance-page">第 {{ page }} / {{ pages }} 页</span>
    <button type="button" :disabled="loading || page >= pages" @click="page++">下一页</button>
  </nav>
</template>
