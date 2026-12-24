import { api } from '../platform/module.js'

export function askQuestion(text, replyTo = null) {
  return api('questions', { text, replyTo })
}

/**
 * 流式问答（SSE）：逐段回调 onToken，完成后返回 done 事件里的完整 Answer（已落库）。
 * 事件：data: {"type":"token","text":...} / {"type":"done","answer":{...}} / {"type":"error","message":...}
 */
export async function askQuestionStream(text, replyTo, { onToken } = {}) {
  let res
  try {
    res = await fetch('/api/v1/questions/stream', {
      method: 'POST', cache: 'no-store',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ text, replyTo })
    })
  } catch {
    const error = new Error('无法连接服务，请确认后端已启动。')
    error.status = 0
    throw error
  }
  if (!res.ok) {
    let payload = null
    try { payload = await res.json() } catch { payload = null }
    if (res.status === 401) window.dispatchEvent(new Event('session-expired'))
    const error = new Error((payload && payload.message) || '请求失败，请稍后重试。')
    error.status = res.status
    throw error
  }
  const reader = res.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = '', answer = null
  try {
    while (true) {
      const { value, done } = await reader.read()
      if (done) break
      buffer = (buffer + decoder.decode(value, { stream: true })).replace(/\r\n/g, '\n')
      let boundary
      while ((boundary = buffer.indexOf('\n\n')) >= 0) {
        const frame = buffer.slice(0, boundary)
        buffer = buffer.slice(boundary + 2)
        for (const line of frame.split('\n')) {
          if (!line.startsWith('data:')) continue
          const event = JSON.parse(line.slice(5).trim())
          if (event.type === 'token') onToken?.(event.text)
          else if (event.type === 'done') answer = event.answer
          else if (event.type === 'error') throw new Error(event.message)
        }
      }
    }
  } finally {
    try { reader.releaseLock() } catch { /* 已释放 */ }
  }
  if (!answer) throw new Error('流式答复未完整结束，请重试。')
  return answer
}

export function readHistory() {
  return api('questions')
}

export function saveFeedback(id, value, detail) {
  const body = { value }
  if (detail !== undefined) body.detail = detail
  return api('questions/' + id + '/feedback', body)
}

/** 结束卡片内对话（手动点击"对话结束"）：结束后该会话不能再追问，需重新提问。 */
export function endConversation(id) {
  return api('questions/' + id + '/conversation/end', {})
}

/**
 * 打开回答引用的参考资料：新回答带 sourceId 直接取全文；
 * 旧回答没有 sourceId，按来源标题 + 版本号查找当前已发布的同一资料。
 */
export function readPublishedSource(evidence) {
  if (!evidence) return Promise.reject(new Error('缺少资料来源'))
  if (evidence.sourceId) {
    return api('knowledge/published/' + encodeURIComponent(evidence.sourceId))
  }
  const params = new URLSearchParams({ title: evidence.title || '' })
  if (evidence.version) params.set('version', evidence.version)
  return api('knowledge/published/lookup?' + params.toString())
}
