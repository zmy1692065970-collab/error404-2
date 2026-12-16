/**
 * 平台与权限前端接口（成员 A）：统一封装 /api/v1 请求，
 * 失败时抛出带 status / message / requestId 的 Error，由页面展示真实原因，不伪造成功。
 */
export async function api(path, data, { method } = {}) {
  const verb = method || (data === undefined ? 'GET' : 'POST')
  const options = { method: verb, cache: 'no-store', signal: AbortSignal.timeout(10000) }
  if (data !== undefined) {
    options.headers = { 'Content-Type': 'application/json' }
    options.body = JSON.stringify(data)
  }
  let res
  try {
    res = await fetch('/api/v1/' + path, options)
  } catch {
    const error = new Error('无法连接服务，请确认后端已启动。')
    error.status = 0
    throw error
  }
  let payload = null
  if (res.status !== 204) {
    try { payload = await res.json() } catch { payload = null }
  }
  if (!res.ok) {
    // 非登录接口返回 401：会话已过期，通知 App 回到登录页
    if (res.status === 401 && !path.startsWith('auth/')) {
      window.dispatchEvent(new Event('session-expired'))
    }
    const error = new Error((payload && payload.message) || '请求失败，请稍后重试。')
    error.status = res.status
    error.requestId = payload && payload.requestId
    throw error
  }
  return res.status === 204 ? null : payload
}

export const login = (username, password) => api('auth/login', { username, password })
export const register = (username, password) => api('auth/register', { username, password })
export const staffLogin = (username, password) => api('auth/staff/login', { username, password })
export const me = () => api('auth/me')
export const logout = () => api('auth/logout', {})
