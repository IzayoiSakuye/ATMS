import { shallowRef, watch } from 'vue'
import { attendanceErrorMessage, type Page } from '../../api/attendance.ts'

/** 分页及刷新共享同一请求队列，筛选变化时丢弃旧响应。 */
export function useAttendanceList<T>(
  load: (page: number, signal: AbortSignal) => Promise<Page<T>>,
  query: () => string,
) {
  const page = shallowRef(1)
  const revision = shallowRef(0)
  const data = shallowRef<Page<T>>()
  const loading = shallowRef(false)
  const error = shallowRef('')

  watch([query, page, revision], async ([key, currentPage], [previousKey], onCleanup) => {
    if (key !== previousKey && currentPage !== 1) {
      page.value = 1
      return
    }
    if (key !== previousKey) data.value = undefined
    if (!key) {
      loading.value = false
      error.value = ''
      return
    }

    const controller = new AbortController()
    onCleanup(() => controller.abort())
    loading.value = true
    error.value = ''
    try {
      const result = await load(currentPage, controller.signal)
      if (!controller.signal.aborted) data.value = result
    } catch (failure) {
      if (!controller.signal.aborted) error.value = attendanceErrorMessage(failure)
    } finally {
      if (!controller.signal.aborted) loading.value = false
    }
  }, { immediate: true })

  return { page, data, loading, error, refresh: () => { revision.value++ } }
}
