import { staffLogin, logout, me } from '../platform/module.js'

export const topics = [
  { name: '校园卡', question: '校园卡丢了怎么办？', mark: '卡' },
  { name: '教务', question: '怎么申请在读证明？', mark: '教' },
  { name: '后勤', question: '宿舍设施坏了怎么报修？', mark: '修' },
  { name: '学生事务', question: '学生证丢了怎么补办？', mark: '证' }
]

export const categories = ['校园卡', '教务', '后勤', '学生事务', '学校规章', '其他']

/**
 * 知识运营接口（成员 C）。身份来自成员 A 的统一登录会话（cookie），
 * 不再使用 X-Admin-User / X-Admin-Role 模拟请求头。
 */
async function adminApi(path, { method = 'GET', body, form, timeout = 15000 } = {}) {
  const options = { method, cache: 'no-store', signal: AbortSignal.timeout(timeout) }
  if (form !== undefined) {
    options.body = form
  } else if (body !== undefined) {
    options.headers = { 'Content-Type': 'application/json' }
    options.body = JSON.stringify(body)
  }
  let res
  try {
    res = await fetch('/api/v1/admin/knowledge' + path, options)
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
    if (res.status === 401) window.dispatchEvent(new Event('session-expired'))
    const error = new Error((payload && payload.message) || '请求失败，请稍后重试。')
    error.status = res.status
    throw error
  }
  return payload
}

export const admin = {
  /** 统一工作人员登录：返回 { kind, id, username, name, role, departments } */
  login: (username, password) => staffLogin(username, password),
  logout: () => logout(),
  current: () => me(),
  list: (status) => adminApi(status ? '?status=' + encodeURIComponent(status) : ''),
  /** 分页 + 关键词筛选：返回 { items, total, page, size } */
  listPage: (status, q, page = 0, size = 20) => {
    const params = new URLSearchParams()
    if (status) params.set('status', status)
    if (q) params.set('q', q)
    params.set('page', String(page))
    params.set('size', String(size))
    return adminApi('/page?' + params.toString())
  },
  create: (form) => adminApi('', { method: 'POST', body: form }),
  update: (id, form) => adminApi('/' + id, { method: 'PUT', body: form }),
  /** 调整有效期：已发布条目直接生效并同步检索元数据 */
  validity: (id, form) => adminApi('/' + id + '/validity', { method: 'PUT', body: form }),
  submit: (id) => adminApi('/' + id + '/submit', { method: 'POST' }),
  withdraw: (id) => adminApi('/' + id + '/withdraw', { method: 'POST' }),
  approve: (id) => adminApi('/' + id + '/approve', { method: 'POST' }),
  reject: (id, reason) => adminApi('/' + id + '/reject', { method: 'POST', body: { reason } }),
  offline: (id) => adminApi('/' + id + '/offline', { method: 'POST' }),
  reviews: () => adminApi('/reviews'),
  expire: () => adminApi('/expire', { method: 'POST' }),
  /** 导入 Word / Markdown：返回 { filename, title, body, charCount }，不直接落库 */
  importFile: (file) => {
    const form = new FormData()
    form.append('file', file)
    return adminApi('/import', { method: 'POST', form, timeout: 30000 })
  }
}
