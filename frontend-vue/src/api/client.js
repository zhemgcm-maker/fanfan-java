const API_BASE = (import.meta.env.VITE_API_BASE || '/api').replace(/\/+$/, '')

export class ApiError extends Error {
  constructor(message, status, payload) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.payload = payload
  }
}

function endpoint(path) {
  return `${API_BASE}${path.startsWith('/') ? path : `/${path}`}`
}

export async function request(
  path,
  { method = 'GET', body, headers = {}, timeout = 30000 } = {}
) {
  const controller = new AbortController()
  const timer = window.setTimeout(() => controller.abort(), timeout)
  const token = localStorage.getItem('fanfan_vue_token') || ''
  const requestHeaders = {
    Accept: 'application/json',
    ...headers
  }

  if (body !== undefined) {
    requestHeaders['Content-Type'] = 'application/json'
  }
  if (token) {
    requestHeaders.Authorization = `Bearer ${token}`
  }

  let response
  try {
    response = await fetch(endpoint(path), {
      method,
      headers: requestHeaders,
      body: body === undefined ? undefined : JSON.stringify(body),
      signal: controller.signal
    })
  } catch (error) {
    if (error.name === 'AbortError') {
      throw new ApiError('请求超时，请稍后再试', 0, null)
    }
    throw new ApiError('连接不上后端，请检查服务是否启动', 0, null)
  } finally {
    window.clearTimeout(timer)
  }

  const contentType = response.headers.get('content-type') || ''
  const payload = contentType.includes('application/json')
    ? await response.json().catch(() => null)
    : await response.text().catch(() => '')

  if (!response.ok) {
    if (response.status === 401) {
      localStorage.removeItem('fanfan_vue_token')
      localStorage.removeItem('fanfan_vue_user')
      window.dispatchEvent(new CustomEvent('fanfan:unauthorized'))
    }
    const message =
      payload?.error ||
      payload?.message ||
      (typeof payload === 'string' && payload) ||
      `HTTP ${response.status}`
    throw new ApiError(message, response.status, payload)
  }

  return payload
}

export const api = {
  get: (path, options = {}) => request(path, options),
  post: (path, body, options = {}) => request(path, { ...options, method: 'POST', body }),
  put: (path, body, options = {}) => request(path, { ...options, method: 'PUT', body })
}
