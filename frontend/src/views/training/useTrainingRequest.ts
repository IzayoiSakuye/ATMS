import { shallowRef, watch, type WatchSource } from 'vue'
import { authErrorMessage } from '../../api/auth.ts'
import { ApiError } from '../../api/request.ts'
import { useAuthSession } from '../../composables/useAuthSession.ts'

export function useTrainingRequest<Query, Result>(
  query: WatchSource<Query | undefined>,
  load: (token: string, signal: AbortSignal, query: Query) => Promise<Result>,
  describeError = authErrorMessage,
) {
  const { withSession } = useAuthSession()
  const data = shallowRef<Result>()
  const loading = shallowRef(false)
  const error = shallowRef('')
  const notFound = shallowRef(false)
  const revision = shallowRef(0)

  watch([query, revision], async ([value], _, onCleanup) => {
    const controller = new AbortController()
    onCleanup(() => controller.abort())
    data.value = undefined
    loading.value = value !== undefined
    error.value = ''
    notFound.value = false
    if (value === undefined) return

    try {
      const result = await withSession(token => load(token, controller.signal, value))
      if (!controller.signal.aborted) data.value = result
    } catch (failure) {
      if (controller.signal.aborted) return
      notFound.value = failure instanceof ApiError && failure.code === 'USER_NOT_FOUND'
      error.value = notFound.value ? '该队员不存在或已停用。' : describeError(failure)
    } finally {
      if (!controller.signal.aborted) loading.value = false
    }
  }, { immediate: true })

  return { data, loading, error, notFound, reload: () => { revision.value++ } }
}
