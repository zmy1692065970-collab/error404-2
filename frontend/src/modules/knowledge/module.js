export const topics = [
  { name: '校园卡', question: '校园卡丢了怎么办？', mark: '卡' },
  { name: '教务', question: '怎么申请在读证明？', mark: '教' },
  { name: '后勤', question: '宿舍设施坏了怎么报修？', mark: '修' },
  { name: '学生事务', question: '学生证丢了怎么补办？', mark: '证' }
]

export const categories = ['校园卡', '教务', '后勤', '学生事务', '其他']

/**
 * 知识运营接口。演示阶段身份走请求头（X-Admin-User / X-Admin-Role），
 * 等 A 的登录与角色上线后改成会话身份即可，前端调用方式不变。
 */
export async function adminApi(identity, path, { method = 'GET', body } = {}) {
  let res
  try {
    res = await fetch('/api/v1/admin/knowledge' + path, {
      method,
      headers: {
        'Content-Type': 'application/json',
        // 请求头只能是 ASCII：中文操作人先 URL 编码，后端解码后落库
        'X-Admin-User': encodeURIComponent(identity.user),
        'X-Admin-Role': identity.role
      },
      body: body === undefined ? undefined : JSON.stringify(body),
      cache: 'no-store',
      signal: AbortSignal.timeout(15000)
    })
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
    const error = new Error((payload && payload.message) || '请求失败，请稍后重试。')
    error.status = res.status
    throw error
  }
  return payload
}

/** 演示后台账号登录：返回 { username, name, role }，前端据此设置操作人身份。 */
export async function adminLogin(username, password) {
  let res
  try {
    res = await fetch('/api/v1/admin/knowledge/login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username, password }),
      cache: 'no-store',
      signal: AbortSignal.timeout(10000)
    })
  } catch {
    const error = new Error('无法连接服务，请确认后端已启动。')
    error.status = 0
    throw error
  }
  let payload = null
  try { payload = await res.json() } catch { payload = null }
  if (!res.ok) {
    const error = new Error((payload && payload.message) || '账号或密码不正确。')
    error.status = res.status
    throw error
  }
  return payload
}

export const admin = {
  list: (identity, status) => adminApi(identity, status ? '?status=' + encodeURIComponent(status) : ''),
  create: (identity, form) => adminApi(identity, '', { method: 'POST', body: form }),
  update: (identity, id, form) => adminApi(identity, '/' + id, { method: 'PUT', body: form }),
  submit: (identity, id) => adminApi(identity, '/' + id + '/submit', { method: 'POST' }),
  withdraw: (identity, id) => adminApi(identity, '/' + id + '/withdraw', { method: 'POST' }),
  approve: (identity, id) => adminApi(identity, '/' + id + '/approve', { method: 'POST' }),
  reject: (identity, id, reason) => adminApi(identity, '/' + id + '/reject', { method: 'POST', body: { reason } }),
  offline: (identity, id) => adminApi(identity, '/' + id + '/offline', { method: 'POST' }),
  reviews: (identity) => adminApi(identity, '/reviews'),
  expire: (identity) => adminApi(identity, '/expire', { method: 'POST' })
}
