export const config = {
  apiBaseUrl: '/api/v1',
  authorizationHeader: 'Authorization',
  authorizationScheme: 'Bearer',
  requestTimeoutMs: 10_000,
  devProxyTarget: 'http://127.0.0.1:8080',
} as const
