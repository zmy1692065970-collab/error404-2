export const statuses = ['待受理', '处理中', '已回复', '已关闭', '已撤销']
export const phrases = [
  { title: '首次接待', body: '您好，您的咨询已受理。我会先核实相关情况，再向您反馈。' },
  { title: '补充信息', body: '方便补充一下办理时间、办理渠道和遇到问题的具体步骤吗？请勿发送密码、验证码等敏感信息。' },
  { title: '进度反馈', body: '您好，您的问题还在核实中，有新进展我会在这条咨询中回复您。感谢您的耐心等待。' },
  { title: '确认解决', body: '请问以上回复是否解决了您的问题？如已解决，您可以确认关闭咨询单。如果仍有疑问，请继续留言。' }
]
export function dayKey(value) {
  const d = new Date(value)
  return [d.getFullYear(), d.getMonth() + 1, d.getDate()].map(n => String(n).padStart(2, '0')).join('-')
}
export function weekCounts(tickets, now) {
  const counts = new Map()
  for (const t of tickets) {
    const key = dayKey(t.createdAt)
    counts.set(key, (counts.get(key) || 0) + 1)
  }
  return Array.from({ length: 7 }, (_, i) => {
    const date = new Date(now)
    date.setDate(date.getDate() + i - 6)
    const day = dayKey(date)
    return { day, count: counts.get(day) || 0 }
  })
}
export function matches(t, { department, priority, status, query, from, to }) {
  const day = dayKey(t.createdAt)
  return (!priority || t.priority === priority) && (!department || t.department === department) && (!status || t.status === status)
    && (!from || day >= from) && (!to || day <= to)
    && [t.id, t.text, t.lastMessage].some(v => v?.toLowerCase().includes(query.trim().toLowerCase()))
}
export const shortId = id => id.slice(0, 8).toUpperCase()
const formatter = new Intl.DateTimeFormat('zh-CN', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false })
export const formatTime = value => formatter.format(new Date(value))

export const priorities = ['紧急', '较高', '普通', '较低']
export function priorityOrder(a, b) {
  return priorities.indexOf(a.priority || '普通') - priorities.indexOf(b.priority || '普通')
}
export function reminders(tickets, now) {
  return tickets.filter(t => t.status === '待受理' || (t.status === '处理中' && t.lastKind === 'STUDENT'))
    .map(t => {
      const minutes = Math.max(0, Math.floor((now - Date.parse(t.updatedAt || t.createdAt)) / 60000))
      const label = t.lastKind === 'STUDENT' ? '学生追问' : t.lastKind === 'SYSTEM' ? '转入咨询' : '待受理'
      return { ...t, label, minutes, overdue: minutes >= 30 }
    }).sort((a,b) => priorityOrder(a,b) || b.minutes - a.minutes)
}
