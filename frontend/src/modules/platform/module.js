export async function api(path, data) {
  const options = data === undefined ? {} : {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data)
  }
  const res = await fetch('/api/v1/' + path, { ...options, cache: 'no-store', signal: AbortSignal.timeout(10000) })
  if (!res.ok) {
    if (res.status === 401 && !path.startsWith('auth/')) window.dispatchEvent(new Event('session-expired'))
    const error = new Error('请求失败，请重试。')
    error.status = res.status
    throw error
  }
  return res.status === 204 ? null : res.json()
}
