<script setup lang="ts">
import { computed, useTemplateRef, watchEffect } from 'vue'
import { setTrendStroke, type TrendLineStyle } from './trendChart.ts'

const { lineStyle } = defineProps<{ lineStyle: TrendLineStyle }>()
const sample = useTemplateRef('sample')
const width = computed(() => Math.max(48, lineStyle.dash.reduce((sum, segment) => sum + segment, 0)))

watchEffect(() => {
  const canvas = sample.value
  const context = canvas?.getContext('2d')
  if (!canvas || !context) return

  const height = 12
  const ratio = window.devicePixelRatio || 1
  canvas.width = width.value * ratio
  canvas.height = height * ratio
  context.scale(ratio, ratio)
  setTrendStroke(context, lineStyle)
  context.beginPath()
  context.moveTo(0, height / 2)
  context.lineTo(width.value, height / 2)
  context.stroke()
}, { flush: 'post' })
</script>

<template>
  <canvas ref="sample" class="line-sample" :style="{ width: width + 'px' }" aria-hidden="true" />
</template>

<style scoped>
.line-sample { display: block; flex: 0 0 auto; max-width: 100%; height: 12px; }
</style>
