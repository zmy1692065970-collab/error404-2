/**
 * 平台与权限前端接口（成员 A）：统一封装 /api/v1 请求，
 * 失败时抛出带 status / message / requestId 的 Error，由页面展示真实原因，不伪造成功。
 */
export async function api(path, data, { method, timeout = 10000 } = {}) {
  const verb = method || (data === undefined ? 'GET' : 'POST')
  const options = { method: verb, cache: 'no-store', signal: AbortSignal.timeout(timeout) }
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
/** 统一身份认证（SSO）适配位：票据由学校统一认证服务校验；未配置时服务端返回 503 */
export const ssoLogin = (ticket) => api('auth/sso/login', { ticket })
export const me = () => api('auth/me')
export const logout = () => api('auth/logout', {})

/** 审计查询与清理（仅系统管理员） */
export const auditApi = {
  list: ({ result = '', actor = '', limit = 100 } = {}) => {
    const params = new URLSearchParams()
    if (result) params.set('result', result)
    if (actor) params.set('actor', actor)
    params.set('limit', String(limit))
    return api('platform/audit-events?' + params.toString(), undefined)
  },
  cleanup: () => api('platform/audit-events/cleanup', {}, { method: 'POST' })
}

/** 工作人员账号 / 角色 / 授权部门管理（仅系统管理员） */
export const staffAdmin = {
  list: () => api('platform/staff'),
  meta: () => api('platform/staff/meta'),
  create: (form) => api('platform/staff', form),
  update: (id, form) => api('platform/staff/' + encodeURIComponent(id), form, { method: 'PUT' })
}

/** 系统管理首页的只读聚合数据（仅系统管理员） */
export const adminApi = {
  overview: () => api('platform/overview')
}

/** 学生本人资料（姓名/学号/性别/年级/专业/学院/学历层次） */
export const studentProfile = {
  get: () => api('student/profile'),
  save: (form) => api('student/profile', form, { method: 'PUT' })
}
