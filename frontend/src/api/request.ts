import { config } from '../config/index.ts'

export class ApiError extends Error {
  constructor(
    public readonly code: string,
    message: string,
    public readonly status?: number,
  ) {
    super(message)
    this.name = 'ApiError'
  }
}

function isApiEnvelope(value: unknown): value is { code: string; message: string; data: unknown } {
  return typeof value === 'object' && value !== null &&
    'code' in value && typeof value.code === 'string' &&
    'message' in value && typeof value.message === 'string' && 'data' in value
}

/**
 * 请求相对于 apiBaseUrl 的 JSON 接口，受保护操作显式传入会话令牌。
 * @param options Fetch 请求选项。JSON 请求体由调用方序列化。
 * @param accessToken 当前会话的原始访问令牌。请求封装负责添加 Bearer 前缀。
 * @returns 成功响应信封中的 data（可为 null），HTTP 204 时为 undefined。
 */
export async function request<T>(
  path: `/${string}`,
  options: RequestInit = {},
  accessToken?: string,
): Promise<T | undefined> {
  const timeout = AbortSignal.timeout(config.requestTimeoutMs)
  const signal = options.signal ? AbortSignal.any([options.signal, timeout]) : timeout
  const headers = new Headers(options.headers)
  headers.set('Accept', 'application/json')
  if (accessToken) {
    headers.set(config.authorizationHeader, `${config.authorizationScheme} ${accessToken}`)
  }
  if (options.body != null && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json')
  }

  try {
    const response = await fetch(`${config.apiBaseUrl}${path}`, { ...options, headers, signal })
    if (response.status === 204) return undefined

    const body: unknown = await response.json().catch((error: unknown) => {
      if (error instanceof SyntaxError) return undefined
      throw error
    })
    const envelope = isApiEnvelope(body) ? body : undefined
    if (envelope && envelope.code !== 'SUCCESS') {
      throw new ApiError(envelope.code, envelope.message, response.status)
    }
    if (!response.ok) {
      throw new ApiError('HTTP_ERROR', `请求失败（HTTP ${response.status}）`, response.status)
    }
    if (!envelope) {
      throw new ApiError('INVALID_RESPONSE', '服务返回了无效的 JSON 响应', response.status)
    }
    return envelope.data as T
  } catch (error) {
    if (error instanceof ApiError) throw error
    if (signal.aborted) {
      if (signal.reason === timeout.reason) {
        throw new ApiError('REQUEST_TIMEOUT', '请求超时，请稍后重试')
      }
      throw new ApiError('REQUEST_ABORTED', '请求已取消')
    }
    throw new ApiError('NETWORK_ERROR', '无法连接服务，请检查网络后重试')
  }
}
