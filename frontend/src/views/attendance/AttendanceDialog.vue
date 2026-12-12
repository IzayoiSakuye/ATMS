<script setup lang="ts">
import { onMounted, useId, useTemplateRef } from 'vue'

const { busy } = defineProps<{ title: string; busy?: boolean }>()
const emit = defineEmits<{ close: [] }>()
const dialog = useTemplateRef<HTMLDialogElement>('dialog')
const titleId = useId()

/** 原生模态框限制 Tab 范围，并在关闭时将焦点交回触发按钮。 */
onMounted(() => dialog.value?.showModal())

/** 保存成功时走与关闭按钮相同的焦点恢复流程。 */
function close() {
  dialog.value?.close()
}

/** 保存期间维持同一表单，避免关闭后重复提交。 */
function cancel(event: Event) {
  if (busy) event.preventDefault()
}

defineExpose({ close })
</script>

<template>
  <dialog ref="dialog" class="attendance-dialog" :aria-labelledby="titleId" @close="emit('close')" @cancel="cancel">
    <div class="attendance-toolbar">
      <h2 :id="titleId">{{ title }}</h2>
      <form method="dialog"><button type="submit" :disabled="busy">关闭</button></form>
    </div>
    <slot />
  </dialog>
</template>
