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
