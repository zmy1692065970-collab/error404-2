export async function api(path, data) {
  const options = data === undefined ? {} : {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data)
  }
  const res = await fetch('/api/v1/' + path, { ...options, signal: AbortSignal.timeout(10000) })
  if (!res.ok) throw new Error('请求失败，请检查连接后重试。')
  return res.status === 204 ? null : res.json()
}
