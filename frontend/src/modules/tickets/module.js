import { api } from '../platform/module.js'

/** 承接部门使用规范全称，与后端 staff_account.departments 的取值保持一致。 */
export const departmentOptions = [
  { name: '学生事务中心', desc: '学生证与日常事务', mark: '证', tone: 'amber' },
  { name: '教务处', desc: '在读证明与教务事项', mark: '教', tone: 'violet' },
  { name: '后勤保障处', desc: '宿舍报修与后勤服务', mark: '修', tone: 'green' },
  { name: '校园卡服务中心', desc: '挂失、补卡与校园卡', mark: '卡', tone: 'blue' }
]
export const departments = departmentOptions.map(item => item.name)

export function createTicket(submission) {
  return api('tickets', submission)
}

export function listTickets() {
  return api('tickets')
}

/** 人工客服工作台：仅返回当前账号授权部门的咨询单。 */
export function listDepartmentTickets() {
  return api('tickets/staff')
}

/** 咨询单详情：返回 { ticket, messages }；学生本人或授权部门客服可读。 */
export function getTicket(id) {
  return api('tickets/' + encodeURIComponent(id))
}

/** 发送消息：学生追问或客服回复，身份由登录会话决定。 */
export function sendTicketMessage(id, body) {
  return api('tickets/' + encodeURIComponent(id) + '/messages', { body })
}

export function acceptTicket(id) {
  return api('tickets/' + encodeURIComponent(id) + '/accept', {})
}

export function closeTicket(id) {
  return api('tickets/' + encodeURIComponent(id) + '/close', {})
}

export function reopenTicket(id) {
  return api('tickets/' + encodeURIComponent(id) + '/reopen', {})
}

/** 学生撤销尚未终结的咨询单。 */
export function withdrawTicket(id) {
  return api('tickets/' + encodeURIComponent(id) + '/withdraw', {})
}

export const addNote = (id, body) => api('tickets/' + encodeURIComponent(id) + '/notes', { body })
export const prioritize = (id, priority) => api('tickets/' + encodeURIComponent(id) + '/priority', { priority })
export const routeTicket = (id, department, reason) => api('tickets/' + encodeURIComponent(id) + '/transfer', { department, reason })
export const rateTicket = (id, stars) => api('tickets/' + encodeURIComponent(id) + '/rating', { stars })
export const transferConsent = (id, allowed) => api('tickets/' + encodeURIComponent(id) + '/transfer-consent', { allowed })

export const assistTicket = (id, draft = '') => api('tickets/' + encodeURIComponent(id) + '/assist', { draft }, { timeout: 60000 })

/** 客服把已回复的咨询单交 AI 整理成知识条目初稿（不落库）。 */
export const knowledgeDraft = id => api('tickets/' + encodeURIComponent(id) + '/knowledge-draft', {}, { timeout: 60000 })

/** 客服修改初稿后申请入知识库，进入待审核。 */
export const proposeKnowledge = (id, form) => api('tickets/' + encodeURIComponent(id) + '/knowledge-proposal', form, { timeout: 20000 })
