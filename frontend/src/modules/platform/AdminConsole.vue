<script setup>
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { auditApi, staffAdmin } from './module.js'
import AdminOverview from './AdminOverview.vue'

const props = defineProps({ identity: Object })
const emit = defineEmits(['logout', 'back'])

const ROLE_LABELS = { STAFF: '知识维护', AGENT: '人工客服', ADMIN: '系统管理员' }
const ROLE_HINTS = {
  STAFF: '可编写知识条目并审核其他同事提交的内容；不能审核自己编写或提交的条目。',
  AGENT: '仅可查看、受理并回复被授权部门的学生咨询单，不能进入知识审核台。',
  ADMIN: '负责审计查询、保留清理与工作人员账号管理；不自动获得知识审核或工单处理权限。'
}
const RESULT_LABELS = { SUCCESS: '成功', DENIED: '拒绝', FAILED: '失败' }
const RESULT_ROLE_LABELS = { STAFF: '知识维护', AGENT: '人工客服', ADMIN: '管理员', STUDENT: '学生', SYSTEM: '系统' }
const ACTION_LABELS = {
  LOGIN_SUCCESS: '登录成功', LOGIN_FAILED: '登录失败', LOGOUT: '退出登录', STUDENT_REGISTERED: '学生注册',
  ACCESS_DENIED: '越权访问被拒绝', STAFF_ACCOUNT_CREATED: '新建工作人员账号', STAFF_ACCOUNT_UPDATED: '更新工作人员账号',
  KNOWLEDGE_CREATED: '新建知识草稿', KNOWLEDGE_DRAFT_UPDATED: '修改知识草稿', KNOWLEDGE_SUBMITTED: '提交知识审核',
  KNOWLEDGE_WITHDRAWN: '撤回知识送审', KNOWLEDGE_APPROVED: '审核通过并发布', KNOWLEDGE_REJECTED: '审核驳回',
  KNOWLEDGE_OFFLINED: '下架知识条目', KNOWLEDGE_EXPIRED: '知识到期自动下架', KNOWLEDGE_REVIEW: '知识审核被拦截',
  TICKET_CREATED: '学生提交咨询', TICKET_ACCEPTED: '客服受理咨询', TICKET_REPLIED: '客服回复咨询',
  TICKET_MESSAGE_SENT: '补充咨询消息', TICKET_CLOSED: '学生确认关闭咨询', TICKET_REOPENED: '学生重新开启咨询',
  TICKET_WITHDRAWN: '学生撤销咨询', AUDIT_RETENTION_CLEANED: '清理过期审计'
}
const FALLBACK_ROLES = ['STAFF', 'AGENT', 'ADMIN']
const FALLBACK_DEPTS = ['教务处', '学生事务中心', '后勤保障处', '校园卡服务中心']
const NAV_ITEMS = [
  { key: 'overview', label: '运行概览', hint: '态势与快捷入口', path: '运行概览' },
  { key: 'audit', label: '审计事件', hint: '操作留痕与导出', path: '审计事件' },
  { key: 'staff', label: '账号与权限', hint: '人员与授权管理', path: '账号与权限' }
]
const AUDIT_RESULTS = [{ value: '', label: '全部' }, { value: 'SUCCESS', label: '成功' }, { value: 'DENIED', label: '拒绝' }, { value: 'FAILED', label: '失败' }]

const tab = ref('overview')
const notice = ref('')
const todayLabel = new Intl.DateTimeFormat('zh-CN', { year: 'numeric', month: 'long', day: 'numeric', weekday: 'short' }).format(new Date())
const currentNav = computed(() => NAV_ITEMS.find(item => item.key === tab.value) || NAV_ITEMS[0])

const audit = ref([]), auditError = ref(''), auditLoading = ref(false)
const auditResult = ref(''), auditActor = ref(''), auditLimit = ref(100), cleaning = ref(false)

const staff = ref([]), staffError = ref(''), staffLoading = ref(false), metaLoaded = ref(false), togglingId = ref('')
const meta = reactive({ roles: [], departments: [] })
const editing = ref(false), saving = ref(false), formError = ref('')
const form = reactive({ id: null, username: '', name: '', role: 'STAFF', departments: [], enabled: true, password: '' })
const staffQuery = ref(''), staffRole = ref(''), staffStatus = ref('')

const roles = computed(() => (meta.roles.length ? meta.roles : FALLBACK_ROLES))
const departments = computed(() => (meta.departments.length ? meta.departments : FALLBACK_DEPTS))
const isSelf = computed(() => Boolean(form.id && props.identity && props.identity.id === form.id))
const staffSummary = computed(() => {
  const stats = { total: staff.value.length, enabled: 0, disabled: 0, STAFF: 0, AGENT: 0, ADMIN: 0 }
  for (const row of staff.value) {
    if (row.enabled) stats.enabled++
    else stats.disabled++
    if (stats[row.role] !== undefined) stats[row.role]++
  }
  return stats
})
const hasStaffFilters = computed(() => Boolean(staffQuery.value.trim() || staffRole.value || staffStatus.value))
const filteredStaff = computed(() => {
  const keyword = staffQuery.value.trim().toLowerCase()
  return staff.value.filter(row => {
    if (keyword && !row.username.toLowerCase().includes(keyword) && !row.name.toLowerCase().includes(keyword)) return false
    if (staffRole.value && row.role !== staffRole.value) return false
    if (staffStatus.value === 'enabled' && !row.enabled) return false
    if (staffStatus.value === 'disabled' && row.enabled) return false
    return true
  })
})
const formRoleHint = computed(() => ROLE_HINTS[form.role] || '')

const clockFmt = new Intl.DateTimeFormat('zh-CN', { hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: false })
const shortDateFmt = new Intl.DateTimeFormat('zh-CN', { month: '2-digit', day: '2-digit' })
const fullDateFmt = new Intl.DateTimeFormat('zh-CN', { year: 'numeric', month: '2-digit', day: '2-digit' })
function asDate(value) { const date = value ? new Date(value) : null; return date && !Number.isNaN(date.getTime()) ? date : null }
function formatClock(value) { const date = asDate(value); return date ? clockFmt.format(date) : '—' }
function formatShortDate(value) { const date = asDate(value); return date ? shortDateFmt.format(date) : '' }
function formatDate(value) { const date = asDate(value); return date ? fullDateFmt.format(date) : '—' }
function formatDateTime(value) { const date = asDate(value); return date ? date.toLocaleString('zh-CN', { hour12: false }) : '—' }
function actionLabel(action) { return ACTION_LABELS[action] || action || '审计事件' }
function roleLabel(role) { return RESULT_ROLE_LABELS[role] || role || '' }

async function loadAudit() {
  auditLoading.value = true; auditError.value = ''
  try {
    audit.value = await auditApi.list({ result: auditResult.value, actor: auditActor.value, limit: auditLimit.value }) || []
  } catch (e) {
    auditError.value = e.message || '读取审计事件失败。'
  } finally {
    auditLoading.value = false
  }
}
function setAuditResult(value) {
  if (auditResult.value === value) return
  auditResult.value = value
  loadAudit()
}
function clearAuditFilters() {
  auditResult.value = ''; auditActor.value = ''
  loadAudit()
}

function csvCell(value) {
  let text = value == null ? '' : String(value)
  if (/^[=+\-@]/.test(text)) text = "'" + text
  return '"' + text.replaceAll('"', '""') + '"'
}
function exportAudit() {
  if (!audit.value.length) return
  notice.value = ''
  const header = ['编号', '发生时间', '动作', '动作说明', '主体', '主体角色', '结果', '对象类型', '对象标识', '原因或说明', '请求标识']
  const rows = audit.value.map(event => [event.id, formatDateTime(event.occurredAt), event.action, actionLabel(event.action),
    event.actorName, event.actorRole, RESULT_LABELS[event.result] || event.result, event.targetType, event.targetId,
    event.reason, event.requestId].map(csvCell).join(','))
  const blob = new Blob(['\ufeff' + [header.map(csvCell).join(','), ...rows].join('\r\n')], { type: 'text/csv;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  const stamp = new Date().toISOString().slice(0, 19).replaceAll(':', '-')
  link.href = url; link.download = `audit-events-${stamp}.csv`
  document.body.appendChild(link); link.click(); link.remove()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
  notice.value = `已按当前筛选导出 ${audit.value.length} 条审计事件为 CSV。`
}

async function cleanupAudit() {
  if (cleaning.value) return
  if (!window.confirm('将清理超过保留期（默认 180 天）的审计事件，并写入一条清理记录。确定继续？')) return
  cleaning.value = true; auditError.value = ''; notice.value = ''
  try {
    const result = await auditApi.cleanup()
    notice.value = `审计清理完成：删除 ${result.removed} 条，当前保留 ${result.retentionDays} 天。`
    await loadAudit()
  } catch (e) {
    auditError.value = e.message || '清理失败，请稍后重试。'
  } finally {
    cleaning.value = false
  }
}

async function loadStaff() {
  staffLoading.value = true; staffError.value = ''
  try {
    staff.value = await staffAdmin.list() || []
  } catch (e) {
    staffError.value = e.message || '读取工作人员账号失败。'
  } finally {
    staffLoading.value = false
  }
}
async function loadMeta() {
  try {
    const value = await staffAdmin.meta()
    meta.roles = value.roles ?? []
    meta.departments = value.departments ?? []
    metaLoaded.value = true
  } catch {
    // 保留内置可选项，具体错误由列表请求展示。
  }
}
function clearStaffFilters() { staffQuery.value = ''; staffRole.value = ''; staffStatus.value = '' }

function startCreate() {
  Object.assign(form, { id: null, username: '', name: '', role: 'STAFF', departments: [], enabled: true, password: '' })
  formError.value = ''; editing.value = true
}
function startEdit(row) {
  Object.assign(form, {
    id: row.id, username: row.username, name: row.name, role: row.role,
    departments: [...(row.departments || [])], enabled: row.enabled, password: ''
  })
  formError.value = ''; editing.value = true
}
function closeEditor() { if (!saving.value) editing.value = false }
function toggleDepartment(dept) {
  if (form.role !== 'AGENT') return
  const index = form.departments.indexOf(dept)
  if (index >= 0) form.departments.splice(index, 1)
  else form.departments.push(dept)
}
async function save() {
  formError.value = ''
  if (!form.name.trim()) { formError.value = '请填写姓名。'; return }
  if (form.role === 'AGENT' && !form.departments.length) { formError.value = '人工客服至少需要授权一个部门。'; return }
  const payload = {
    name: form.name.trim(), role: form.role,
    departments: form.role === 'AGENT' ? [...form.departments] : [], enabled: form.enabled
  }
  if (form.id === null) {
    if (!form.username.trim()) { formError.value = '请填写账号。'; return }
    if (form.password.length < 8) { formError.value = '初始密码至少 8 位。'; return }
    payload.username = form.username.trim(); payload.password = form.password
  } else if (form.password) {
    if (form.password.length < 8) { formError.value = '新密码至少 8 位。'; return }
    payload.password = form.password
  }
  saving.value = true; notice.value = ''
  try {
    if (form.id === null) {
      await staffAdmin.create(payload)
      notice.value = `已创建工作人员账号 ${payload.username}，该账号已按所选角色与部门获得权限。`
    } else {
      await staffAdmin.update(form.id, payload)
      notice.value = `已更新 ${form.username}；角色与部门变更在其下一次请求立即生效，停用则立即失效。`
    }
    editing.value = false
    await loadStaff()
  } catch (e) {
    formError.value = e.message || '保存失败，请检查填写内容。'
  } finally {
    saving.value = false
  }
}
async function toggleStaff(row) {
  if (togglingId.value || row.id === props.identity?.id) return
  const next = !row.enabled
  const effect = next ? '启用后该账号可重新登录并使用被授权功能。' : '停用后该账号的现有会话将在下一次请求立即失效。'
  if (!window.confirm(`确定${next ? '启用' : '停用'} ${row.name}（${row.username}）？${effect}`)) return
  togglingId.value = row.id; staffError.value = ''; notice.value = ''
  try {
    await staffAdmin.update(row.id, { enabled: next })
    notice.value = `已${next ? '启用' : '停用'} ${row.username}，操作已写入审计。`
    await loadStaff()
  } catch (e) {
    staffError.value = e.message || '更新账号状态失败。'
  } finally {
    togglingId.value = ''
  }
}

function switchTab(next) {
  if (tab.value === next) return
  tab.value = next; notice.value = ''
  if (next === 'audit') loadAudit()
  else if (next === 'staff') { loadStaff(); if (!metaLoaded.value) loadMeta() }
}
function navigateFromOverview(payload = {}) {
  const target = typeof payload === 'string' ? { tab: payload } : payload
  const next = target.tab || 'audit'
  tab.value = next; notice.value = ''
  if (next === 'audit') { auditResult.value = target.result || ''; loadAudit() }
  else if (next === 'staff') { loadStaff(); if (!metaLoaded.value) loadMeta() }
}
function createFromOverview() {
  tab.value = 'staff'; notice.value = ''; staffError.value = ''
  loadStaff(); if (!metaLoaded.value) loadMeta()
  nextTick(startCreate)
}
onMounted(() => { loadMeta() })
</script>

<template>
  <div class="workspace admin-workspace">
    <aside class="rail admin-rail">
      <div class="brand"><span class="mark" aria-hidden="true"><i></i><i></i><i></i></span><span>系统管理<span class="brand-sub">ADMIN CONSOLE</span></span></div>
      <p class="rail-caption">治理工作台</p>
      <nav aria-label="管理员导航">
        <button v-for="item in NAV_ITEMS" :key="item.key" :aria-current="tab === item.key ? 'page' : undefined" @click="switchTab(item.key)">
          <span class="nav-icon" aria-hidden="true">
            <svg v-if="item.key === 'overview'" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="3" width="7" height="7" rx="2"/><rect x="14" y="3" width="7" height="7" rx="2"/><rect x="3" y="14" width="7" height="7" rx="2"/><rect x="14" y="14" width="7" height="7" rx="2"/></svg>
            <svg v-else-if="item.key === 'audit'" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M4 5.5A2.5 2.5 0 0 1 6.5 3h9L20 7.5v11a2.5 2.5 0 0 1-2.5 2.5h-11A2.5 2.5 0 0 1 4 18.5v-13Z"/><path d="M15 3v5h5M8 12h8M8 16h5"/></svg>
            <svg v-else viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M12 3 4.8 6v5.6c0 4.2 2.9 7.6 7.2 9.4 4.3-1.8 7.2-5.2 7.2-9.4V6L12 3Z"/><path d="m8.8 12 2.2 2.2 4.3-4.6"/></svg>
          </span>
          <span class="nav-copy"><strong>{{ item.label }}</strong><small>{{ item.hint }}</small></span>
        </button>
      </nav>
      <div class="admin-ident">
        <span class="ident-icon" aria-hidden="true"><svg viewBox="0 0 24 24"><path d="M12 3 4.8 6v5.6c0 4.2 2.9 7.6 7.2 9.4 4.3-1.8 7.2-5.2 7.2-9.4V6L12 3Z"/><path d="m8.8 12 2.2 2.2 4.3-4.6"/></svg></span>
        <div><small>当前身份 · {{ identity?.name || '系统管理员' }}</small><p>守住权限边界，让每次操作都有迹可循。</p></div>
      </div>
      <div class="account">
        <span class="avatar" aria-hidden="true">系</span>
        <div class="account-copy"><small>系统管理员</small><strong>{{ identity?.username }}</strong></div>
        <button class="logout-btn" type="button" @click="emit('logout')"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M10 4H5v16h5M14 8l4 4-4 4M18 12H9"/></svg><span>退出</span></button>
      </div>
    </aside>

    <main class="desk admin-main">
      <header class="admin-topbar">
        <div class="breadcrumb"><span class="crumb-root">系统管理</span><i>/</i><strong>{{ currentNav.path }}</strong></div>
        <div class="topbar-right"><span class="online-indicator"><i></i>管理台在线</span><span class="topbar-date">{{ todayLabel }}</span></div>
      </header>
      <p v-if="notice" role="status" class="notice"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="m5 12.5 4.3 4L19 6.8"/></svg><span>{{ notice }}</span><button type="button" aria-label="关闭提示" @click="notice = ''">×</button></p>

      <AdminOverview v-if="tab === 'overview'" :identity="identity" @navigate="navigateFromOverview" @create="createFromOverview" />

      <section v-else-if="tab === 'audit'" class="page audit-page">
        <div class="page-head">
          <div><p class="page-kicker">AUDIT TRAIL</p><h1>审计事件</h1><p>查看登录、权限拒绝、账号变更与知识审核发布等关键操作留痕。审计只记录操作元数据，不包含对话正文或口令。</p></div>
          <div class="head-actions">
            <button class="btn ghost" type="button" :disabled="auditLoading || !audit.length" @click="exportAudit"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 3v12M7.5 10.5 12 15l4.5-4.5M4 20h16"/></svg>导出 CSV</button>
            <button class="btn danger" type="button" :disabled="cleaning" @click="cleanupAudit"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 7h16M9 7V4.5h6V7M6.5 7l.8 13h9.4l.8-13M10 11v5M14 11v5"/></svg>{{ cleaning ? '清理中…' : '清理过期审计' }}</button>
          </div>
        </div>

        <div class="audit-toolbar">
          <div class="segmented" role="group" aria-label="按结果筛选">
            <button v-for="item in AUDIT_RESULTS" :key="item.value" type="button" :aria-pressed="auditResult === item.value" @click="setAuditResult(item.value)">{{ item.label }}</button>
          </div>
          <form class="actor-search" @submit.prevent="loadAudit">
            <label for="audit-actor">操作主体</label>
            <div><input id="audit-actor" v-model.trim="auditActor" placeholder="如：知识维护专员 / 张三 / system" maxlength="40" autocomplete="off"><button class="btn primary sm" type="submit" :disabled="auditLoading">筛选</button></div>
          </form>
          <div class="toolbar-end">
            <label class="limit-select">显示<select v-model.number="auditLimit" aria-label="审计事件显示数量" @change="loadAudit"><option :value="50">最近 50 条</option><option :value="100">最近 100 条</option><option :value="200">最近 200 条</option></select></label>
            <button class="icon-btn" type="button" :disabled="auditLoading" aria-label="刷新审计事件" title="刷新" @click="loadAudit"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M20 7v5h-5M4 17v-5h5M6.1 8.5A7 7 0 0 1 19 12M17.9 15.5A7 7 0 0 1 5 12"/></svg></button>
          </div>
        </div>

        <div class="result-line">
          <span v-if="auditLoading">正在读取审计事件…</span><span v-else>当前筛选显示 <strong>{{ audit.length }}</strong> 条记录</span>
          <button v-if="auditResult || auditActor" class="text-btn" type="button" @click="clearAuditFilters">清除筛选</button>
        </div>
        <div v-if="auditError" class="inline-alert" role="alert"><span>{{ auditError }}</span><button type="button" @click="loadAudit">重试</button></div>

        <div v-if="auditLoading && !audit.length" class="event-skeletons" aria-hidden="true"><div v-for="item in 3" :key="item"></div></div>
        <div v-else-if="!audit.length && !auditError" class="blank-state">
          <span><svg viewBox="0 0 24 24"><path d="M4 5.5A2.5 2.5 0 0 1 6.5 3h9L20 7.5v11a2.5 2.5 0 0 1-2.5 2.5h-11A2.5 2.5 0 0 1 4 18.5v-13Z"/><path d="M15 3v5h5M8 12h8M8 16h5"/></svg></span>
          <h2>当前筛选下没有审计事件</h2><p>可以调整结果或主体条件，或清除筛选查看全部留痕。</p><button class="btn ghost sm" type="button" @click="clearAuditFilters">清除筛选</button>
        </div>
        <div v-else class="event-list" :class="{ dimmed: auditLoading }" :aria-busy="auditLoading">
          <article v-for="event in audit" :key="event.id" class="event-card" :data-result="event.result">
            <div class="event-time"><strong>{{ formatClock(event.occurredAt) }}</strong><small>{{ formatShortDate(event.occurredAt) }}</small></div>
            <div class="event-main">
              <div class="event-heading"><span class="result-pill" :data-result="event.result"><i></i>{{ RESULT_LABELS[event.result] || event.result }}</span><h2>{{ actionLabel(event.action) }}</h2><code>{{ event.action }}</code></div>
              <p class="event-reason">{{ event.reason || '本次操作未附带补充说明。' }}</p>
              <div class="event-meta">
                <span><svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="8" r="3.5"/><path d="M5 20a7 7 0 0 1 14 0"/></svg>{{ event.actorName || '未知主体' }}<template v-if="event.actorRole"> · {{ roleLabel(event.actorRole) }}</template></span>
                <span><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 3 4.8 6v5.6c0 4.2 2.9 7.6 7.2 9.4 4.3-1.8 7.2-5.2 7.2-9.4V6L12 3Z"/></svg>{{ event.targetType || '未指定对象' }}<code v-if="event.targetId">{{ event.targetId }}</code></span>
                <span class="request-ref"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M10 13a5 5 0 0 0 7.5.5l2-2a5 5 0 0 0-7-7l-1.2 1.2M14 11a5 5 0 0 0-7.5-.5l-2 2a5 5 0 0 0 7 7l1.2-1.2"/></svg>{{ event.requestId || '—' }}</span>
              </div>
            </div>
          </article>
        </div>
      </section>

      <section v-else class="page staff-page">
        <div class="page-head">
          <div><p class="page-kicker">STAFF &amp; ACCESS</p><h1>账号与权限</h1><p>统一管理工作人员账号、角色与授权部门。角色或部门变更在下一次请求立即生效，停用账号会立即切断现有会话，所有变更均写入审计。</p></div>
          <div class="head-actions"><button class="btn ghost" type="button" :disabled="staffLoading" @click="loadStaff"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M20 7v5h-5M4 17v-5h5M6.1 8.5A7 7 0 0 1 19 12M17.9 15.5A7 7 0 0 1 5 12"/></svg>{{ staffLoading ? '同步中…' : '刷新列表' }}</button><button class="btn primary" type="button" @click="startCreate"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 5v14M5 12h14"/></svg>新建账号</button></div>
        </div>

        <div class="staff-summary" aria-label="账号统计">
          <div><span class="summary-icon blue"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M16 20v-1.5a4 4 0 0 0-4-4H7a4 4 0 0 0-4 4V20M9.5 11a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7ZM19 8v6M16 11h6"/></svg></span><span><small>全部账号</small><strong>{{ staffSummary.total }}</strong></span></div>
          <div><span class="summary-icon green"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 3 4.8 6v5.6c0 4.2 2.9 7.6 7.2 9.4 4.3-1.8 7.2-5.2 7.2-9.4V6L12 3Z"/><path d="m8.8 12 2.2 2.2 4.3-4.6"/></svg></span><span><small>已启用</small><strong>{{ staffSummary.enabled }}</strong></span></div>
          <div><span class="summary-icon gray"><svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="9"/><path d="M8 12h8"/></svg></span><span><small>已停用</small><strong>{{ staffSummary.disabled }}</strong></span></div>
          <div class="summary-roles"><span><small>角色分布</small></span><div><span class="role-dot staff"></span>知识维护 <b>{{ staffSummary.STAFF }}</b></div><div><span class="role-dot agent"></span>人工客服 <b>{{ staffSummary.AGENT }}</b></div><div><span class="role-dot admin"></span>系统管理员 <b>{{ staffSummary.ADMIN }}</b></div></div>
        </div>

        <div class="staff-toolbar">
          <label class="search-box"><svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="10.5" cy="10.5" r="6.5"/><path d="m16 16 4.5 4.5"/></svg><input v-model="staffQuery" type="search" placeholder="搜索账号或姓名" aria-label="搜索账号或姓名" autocomplete="off"></label>
          <label class="filter-select">角色<select v-model="staffRole" aria-label="按角色筛选"><option value="">全部角色</option><option v-for="role in roles" :key="role" :value="role">{{ ROLE_LABELS[role] || role }}</option></select></label>
          <label class="filter-select">状态<select v-model="staffStatus" aria-label="按状态筛选"><option value="">全部状态</option><option value="enabled">已启用</option><option value="disabled">已停用</option></select></label>
          <button v-if="hasStaffFilters" class="text-btn clear-filter" type="button" @click="clearStaffFilters">清除筛选</button>
          <span class="match-count">共 <strong>{{ filteredStaff.length }}</strong> / {{ staff.length }} 个账号</span>
        </div>
        <div v-if="staffError" class="inline-alert" role="alert"><span>{{ staffError }}</span><button type="button" @click="loadStaff">重试</button></div>

        <div class="staff-board">
          <div class="staff-grid staff-head"><span>工作人员</span><span>角色</span><span>授权部门</span><span>状态</span><span>操作</span></div>
          <div v-if="staffLoading && !staff.length" class="staff-skeletons" aria-hidden="true"><div v-for="item in 3" :key="item"></div></div>
          <template v-else>
            <div v-for="row in filteredStaff" :key="row.id" class="staff-grid staff-row" :class="{ inactive: !row.enabled }">
              <div class="staff-user"><span class="user-avatar" :data-role="row.role">{{ (row.name || row.username || '?').slice(0, 1) }}</span><span><strong>{{ row.name }}<em v-if="row.id === identity?.id">当前账号</em></strong><small>@{{ row.username }} · 创建于 {{ formatDate(row.createdAt) }}</small></span></div>
              <div class="role-cell"><span class="role-badge" :data-role="row.role"><i></i>{{ ROLE_LABELS[row.role] || row.role }}</span></div>
              <div class="dept-cell"><template v-if="row.role === 'AGENT'"><span v-for="dept in row.departments" :key="dept" class="dept-tag">{{ dept }}</span><span v-if="!row.departments?.length" class="dash">尚未授权部门</span></template><span v-else class="not-applicable">{{ row.role === 'ADMIN' ? '审计与账号管理' : '知识编写与审核' }}</span></div>
              <div class="status-cell"><span class="status-badge" :data-on="row.enabled"><i></i>{{ row.enabled ? '已启用' : '已停用' }}</span></div>
              <div class="row-actions"><button class="row-btn edit" type="button" @click="startEdit(row)">编辑</button><button class="row-btn" :class="row.enabled ? 'disable' : 'enable'" type="button" :disabled="row.id === identity?.id || togglingId === row.id" :title="row.id === identity?.id ? '不能停用当前登录账号' : ''" @click="toggleStaff(row)">{{ togglingId === row.id ? '处理中…' : row.enabled ? '停用' : '启用' }}</button></div>
            </div>
            <div v-if="!filteredStaff.length" class="blank-state compact"><span><svg viewBox="0 0 24 24"><circle cx="12" cy="8" r="3.5"/><path d="M5 20a7 7 0 0 1 14 0"/></svg></span><h2>{{ staff.length ? '没有符合条件的工作人员' : '暂无工作人员账号' }}</h2><p>{{ staff.length ? '可以调整搜索关键词或筛选条件。' : '点击右上角“新建账号”创建第一位工作人员。' }}</p><button v-if="hasStaffFilters" class="btn ghost sm" type="button" @click="clearStaffFilters">清除筛选</button></div>
          </template>
        </div>
        <p class="policy-note"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 3 4.8 6v5.6c0 4.2 2.9 7.6 7.2 9.4 4.3-1.8 7.2-5.2 7.2-9.4V6L12 3Z"/><path d="m8.8 12 2.2 2.2 4.3-4.6"/></svg>权限保护：当前登录管理员不能停用或降级自己，系统至少保留一个启用的管理员账号。知识维护人员不能审核自己编写或提交的条目；人工客服仅能处理授权部门范围内的咨询单。</p>
      </section>
    </main>

    <div v-if="editing" class="veil" @click.self="closeEditor">
      <form class="sheet" role="dialog" aria-modal="true" aria-labelledby="staff-form-title" @submit.prevent="save">
        <header class="sheet-head">
          <div class="sheet-icon"><svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="8" r="3.5"/><path d="M5 20a7 7 0 0 1 14 0"/></svg></div>
          <div><p class="sheet-kicker">{{ form.id ? 'EDIT ACCOUNT' : 'NEW ACCOUNT' }}</p><h2 id="staff-form-title">{{ form.id ? '编辑工作人员账号' : '新建工作人员账号' }}</h2></div>
          <button class="sheet-close" type="button" aria-label="关闭" :disabled="saving" @click="closeEditor">×</button>
        </header>
        <p class="sheet-hint">角色与部门变更后，该账号现有会话的下一次请求立即生效；停用后现有会话立即失效。</p>
        <div class="pair">
          <div><label for="s-username">账号</label><input id="s-username" v-model="form.username" :disabled="!!form.id" required maxlength="24" pattern="[a-z0-9_]{4,24}" autocomplete="off" placeholder="4~24 位小写字母、数字或下划线"><small class="field-hint">{{ form.id ? '账号创建后不可修改。' : '用于登录，创建后不可修改。' }}</small></div>
          <div><label for="s-name">姓名</label><input id="s-name" v-model="form.name" required maxlength="64" placeholder="如 张三"></div>
        </div>
        <div class="pair">
          <div><label for="s-role">角色</label><select id="s-role" v-model="form.role" :disabled="isSelf"><option v-for="role in roles" :key="role" :value="role">{{ ROLE_LABELS[role] || role }}</option></select></div>
          <div><label for="s-pass">{{ form.id ? '重置密码（留空不修改）' : '初始密码' }}</label><input id="s-pass" v-model="form.password" type="password" :required="!form.id" minlength="8" maxlength="128" autocomplete="new-password" placeholder="至少 8 位"></div>
        </div>
        <div class="role-hint"><svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="9"/><path d="M12 11v5M12 8h.01"/></svg><span>{{ formRoleHint }}</span></div>
        <template v-if="form.role === 'AGENT'">
          <label class="dept-label">授权部门 <small>人工客服至少选一个</small></label>
          <div class="dept-options">
            <label v-for="dept in departments" :key="dept" class="dept-check" :class="{ checked: form.departments.includes(dept) }"><input type="checkbox" :checked="form.departments.includes(dept)" @change="toggleDepartment(dept)"><span class="checkmark"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="m5 12.5 4.3 4L19 6.8"/></svg></span>{{ dept }}</label>
          </div>
        </template>
        <label v-if="form.id" class="status-check"><input v-model="form.enabled" type="checkbox" :disabled="isSelf"><span class="switch-ui" aria-hidden="true"></span><span><strong>{{ form.enabled ? '启用账号' : '账号已停用' }}</strong><small>{{ form.enabled ? '该账号可正常登录并使用被授权功能。' : '该账号不能登录，现有会话会在下次请求失效。' }}</small></span></label>
        <p v-if="isSelf" class="self-note"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 3 4.8 6v5.6c0 4.2 2.9 7.6 7.2 9.4 4.3-1.8 7.2-5.2 7.2-9.4V6L12 3Z"/><path d="M12 9v4M12 16h.01"/></svg>当前登录的管理员不能停用、降级自己，也不能修改自己的角色；系统始终保留至少一个启用的管理员。</p>
        <p v-if="formError" class="form-error" role="alert"><svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="9"/><path d="M12 8v5M12 16h.01"/></svg>{{ formError }}</p>
        <div class="sheet-actions"><button type="button" class="btn ghost" :disabled="saving" @click="closeEditor">取消</button><button class="btn primary" :disabled="saving">{{ saving ? '保存中…' : form.id ? '保存修改' : '创建账号' }}</button></div>
      </form>
    </div>
  </div>
</template>

<style scoped>
.admin-workspace { --serif: 'Noto Serif CJK SC', 'Songti SC', 'STSong', 'SimSun', serif; display: grid; grid-template-columns: 254px minmax(0, 1fr); min-height: 100svh; color: #172947; background: radial-gradient(circle at 96% 2%, #e2edff80 0%, transparent 31%), radial-gradient(circle at 15% 96%, #eee8ff5c 0%, transparent 30%), #f4f7fd; }
.admin-rail { position: sticky; top: 0; z-index: 20; align-self: start; display: flex; flex-direction: column; width: 100%; height: 100svh; padding: 31px 19px 19px; overflow: hidden; color: #243a5e; background: radial-gradient(circle at 8% 4%, #dcebff 0%, transparent 32%), radial-gradient(circle at 93% 84%, #e9e7ff80 0%, transparent 30%), linear-gradient(180deg, #ffffff 0%, #f9fbff 58%, #eef4ff 100%); border: 0; border-right: 1px solid #e0e9f6; box-shadow: 8px 0 28px #27477e0d; }
.admin-rail::before { content: ''; position: absolute; top: -78px; right: -105px; width: 245px; height: 245px; border: 1px solid #8db1ef30; border-radius: 50%; box-shadow: 0 0 0 27px #8db1ef12, 0 0 0 54px #8db1ef09; pointer-events: none; }
.admin-rail .brand { position: relative; z-index: 1; display: flex; align-items: center; gap: 10px; flex: none; padding: 0 6px; border: 0; color: #17335d; font: 650 1.05rem/1.35 var(--serif); letter-spacing: .02em; white-space: nowrap; }
.admin-rail .brand .mark { flex: none; width: 27px; height: 27px; color: #3b6ef5; filter: drop-shadow(0 4px 7px #2c5dcc2b); }
.admin-rail .brand .mark i { width: 5px; background: linear-gradient(180deg, #7eabff, #3c6ff2); }
.brand-sub { display: block; margin-top: 3px; color: #7890b6; font: 600 .49rem/1.2 'Segoe UI', sans-serif; letter-spacing: .18em; }
.rail-caption { position: relative; margin: 39px 12px 11px; color: #7d92b2; font-size: .62rem; font-weight: 600; letter-spacing: .17em; }
.admin-workspace .admin-rail nav { position: relative; z-index: 1; display: flex; flex-direction: column; gap: 7px; margin: 0; }
.admin-workspace .admin-rail nav button { display: flex; align-items: center; gap: 11px; width: 100%; padding: 11px 12px; border: 1px solid transparent; border-radius: 14px; background: transparent; color: #536985; text-align: left; transition: background .17s ease, color .17s ease, box-shadow .17s ease, transform .17s ease; }
.admin-workspace .admin-rail nav button:hover { background: #edf4ff; color: #2855c4; }
.admin-workspace .admin-rail nav button[aria-current="page"] { color: #fff; border-color: #ffffff40; background: linear-gradient(115deg, #4b84fb 0%, #3869ee 55%, #315ce0 100%); box-shadow: 0 10px 22px #3a66d533, inset 0 1px 0 #ffffff40; }
.admin-workspace .admin-rail nav button[aria-current="page"]:hover { color: #fff; background: linear-gradient(115deg, #4b84fb 0%, #3869ee 55%, #315ce0 100%); }
.admin-rail .nav-icon { display: grid; place-items: center; flex: none; width: 34px; height: 34px; border-radius: 10px; background: #edf3ff; color: #5d7fbe; font: inherit; transition: background .17s, color .17s; }
.admin-rail .nav-icon svg { width: 19px; height: 19px; }
.admin-workspace .admin-rail nav button:hover .nav-icon { color: #2a57d4; background: #e2edff; }
.admin-workspace .admin-rail nav button[aria-current="page"] .nav-icon { color: #fff; background: #ffffff24; }
.nav-copy { display: flex; flex-direction: column; gap: 2px; flex: 1; min-width: 0; }
.nav-copy strong { color: inherit; font-size: .84rem; font-weight: 600; line-height: 1.35; }
.nav-copy small { overflow: hidden; color: #8b9bb5; font-size: .59rem; font-weight: 400; line-height: 1.4; text-overflow: ellipsis; white-space: nowrap; }
.admin-workspace .admin-rail nav button[aria-current="page"] .nav-copy small { color: #e3edff; }
.admin-ident { position: relative; z-index: 1; margin-top: auto; padding: 14px 12px; border: 1px solid #dbe8fb; border-radius: 15px; background: linear-gradient(135deg, #eff6ff, #f5f9ff); }
.ident-icon { display: grid; place-items: center; width: 28px; height: 28px; margin-bottom: 8px; border-radius: 9px; background: #dceaff; color: #3b72e6; }.ident-icon svg { width: 17px; height: 17px; fill: none; stroke: currentColor; stroke-width: 1.7; stroke-linecap: round; stroke-linejoin: round; }
.admin-ident small { display: block; color: #6c86b0; font-size: .62rem; font-weight: 600; }
.admin-ident p { margin: 5px 0 0; color: #5e789f; font-size: .68rem; line-height: 1.65; }
.admin-workspace .admin-rail .account { display: flex; align-items: center; flex: none; gap: 9px; margin: 12px 0 0; padding: 15px 2px 0; border: 0; border-top: 1px solid #dfe8f5; border-radius: 0; background: transparent; }
.admin-workspace .admin-rail .account .avatar { display: grid; place-items: center; flex: none; width: 35px; height: 35px; border-radius: 12px; background: linear-gradient(135deg, #c6ddff, #73a5fa); color: #1f3f76; font: 700 .92rem/1 var(--serif); box-shadow: 0 6px 14px #27549a26; }
.account-copy { min-width: 0; }.account-copy small { display: block; color: #889ab7; font-size: .57rem; line-height: 1.5; letter-spacing: .05em; }.account-copy strong { display: block; overflow: hidden; color: #223a60; font-size: .77rem; font-weight: 600; line-height: 1.45; text-overflow: ellipsis; white-space: nowrap; }
.admin-workspace .admin-rail .account .logout-btn { display: inline-flex; align-items: center; gap: 4px; flex: none; margin: 0 0 0 auto; padding: 6px 3px; border: 0; border-radius: 7px; background: transparent; color: #57739d; font-size: .66rem; font-weight: 500; }.admin-workspace .admin-rail .account .logout-btn svg { width: 14px; height: 14px; }.admin-workspace .admin-rail .account .logout-btn:hover { color: #2455c9; background: #edf4ff; }
.admin-main { width: 100%; max-width: 1600px; min-width: 0; margin: 0 auto; padding: 0 clamp(24px, 3.5vw, 56px) 62px; background: transparent; }
.admin-topbar { display: flex; align-items: center; justify-content: space-between; gap: 14px; min-height: 68px; border-bottom: 1px solid #e0e9f6; }.admin-topbar .breadcrumb { display: flex; align-items: center; gap: 8px; padding: 0; border: 0; color: #8a9cb8; font-size: .72rem; }.admin-topbar .breadcrumb i { color: #bac7db; font-style: normal; }.admin-topbar .breadcrumb strong { color: #3d5986; font-weight: 600; }
.topbar-right { display: flex; align-items: center; gap: 12px; color: #8a9bb5; font-size: .68rem; }.online-indicator { display: inline-flex; align-items: center; gap: 6px; padding: 4px 10px; border: 1px solid #d7ebe2; border-radius: 999px; background: #f4fbf8; color: #34947b; font-weight: 600; }.online-indicator i { width: 6px; height: 6px; border-radius: 50%; background: #2db28e; box-shadow: 0 0 0 3px #2db28e1b; }
.notice { display: flex; align-items: center; gap: 8px; margin: 15px 0 0; padding: 10px 13px; border: 1px solid #ccecdc; border-radius: 11px; background: #f0fbf5; color: #27765d; font-size: .79rem; }.notice svg { flex: none; width: 16px; height: 16px; fill: none; stroke: currentColor; stroke-width: 1.9; stroke-linecap: round; stroke-linejoin: round; }.notice span { flex: 1; }.notice button { width: 23px; height: 23px; border: 0; border-radius: 6px; background: transparent; color: #589884; font-size: 1rem; line-height: 1; }.notice button:hover { background: #e0f4eb; }
.page { padding-top: 29px; }.page-head { display: flex; align-items: flex-end; justify-content: space-between; gap: 20px; margin-bottom: 23px; }.page-head > div:first-child { max-width: 690px; }.page-kicker { color: #3d75e3; font-size: .61rem; font-weight: 700; letter-spacing: .18em; }.page-head h1 { position: relative; margin-top: 7px; color: #172e55; font: 700 clamp(2rem, 3.1vw, 3rem)/1.23 var(--serif); letter-spacing: -.025em; }.page-head h1::before { content: ''; position: absolute; top: -13px; left: 0; width: 30px; height: 3px; border-radius: 2px; background: linear-gradient(90deg, #3b6ef5, #8a70ea); }.page-head p:not(.page-kicker) { margin-top: 11px; color: #7689a8; font-size: .82rem; line-height: 1.85; }
.head-actions { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 8px; flex: none; }.btn { display: inline-flex; align-items: center; justify-content: center; gap: 6px; min-height: 37px; padding: 8px 14px; border-radius: 10px; font-size: .77rem; font-weight: 650; white-space: nowrap; transition: transform .15s, background .15s, box-shadow .15s, border-color .15s; }.btn svg { width: 15px; height: 15px; fill: none; stroke: currentColor; stroke-width: 1.8; stroke-linecap: round; stroke-linejoin: round; }.btn:hover:enabled { transform: translateY(-1px); }.btn.primary { border: 1px solid #ffffff55; background: linear-gradient(118deg, #4c86fb, #3568ec); color: #fff; box-shadow: 0 8px 18px #3b6ef530; }.btn.ghost { border: 1px solid #d5e1f3; background: #fff; color: #476391; box-shadow: 0 3px 10px #2c53890b; }.btn.ghost:hover:enabled { border-color: #a9c3ed; background: #f8fbff; }.btn.danger { border: 1px solid #f4d2c8; background: #fff8f5; color: #b5664e; }.btn.danger:hover:enabled { background: #fff2ed; border-color: #eeb8a7; }.btn.sm { min-height: 31px; padding: 5px 12px; font-size: .72rem; }.icon-btn { display: grid; place-items: center; width: 35px; height: 35px; border: 1px solid #d5e1f3; border-radius: 9px; background: #fff; color: #5e7aa8; }.icon-btn svg { width: 16px; height: 16px; fill: none; stroke: currentColor; stroke-width: 1.7; stroke-linecap: round; stroke-linejoin: round; }.icon-btn:hover:enabled { background: #f4f9ff; color: #2e63d8; }.text-btn { padding: 3px 0; border: 0; background: transparent; color: #4172da; font-size: .71rem; font-weight: 600; }.text-btn:hover { color: #2454c2; }
.inline-alert { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin: 10px 0; padding: 10px 13px; border: 1px solid #f3c2bc; border-radius: 10px; background: #fff5f4; color: #a24839; font-size: .78rem; }.inline-alert button { flex: none; padding: 4px 11px; border: 0; border-radius: 6px; background: #fbe0dd; color: #9f2c22; font-size: .7rem; font-weight: 650; }

.audit-toolbar { display: flex; flex-wrap: wrap; align-items: flex-end; gap: 12px 15px; padding: 15px 17px; border: 1px solid #dde8f7; border-radius: 17px; background: #fff; box-shadow: 0 9px 25px #2e54900a; }.segmented { display: inline-flex; gap: 3px; padding: 3px; border-radius: 10px; background: #eef4fd; }.segmented button { min-width: 43px; padding: 6px 12px; border: 0; border-radius: 8px; background: transparent; color: #7086a8; font-size: .72rem; font-weight: 600; }.segmented button:hover { color: #2e5bc6; }.segmented button[aria-pressed="true"] { background: #fff; color: #2c60d5; box-shadow: 0 3px 9px #315eac1c; font-weight: 650; }.actor-search { flex: 1; min-width: 225px; max-width: 420px; }.actor-search > label { display: block; margin-bottom: 4px; color: #8a9db9; font-size: .61rem; font-weight: 600; letter-spacing: .03em; }.actor-search > div { display: flex; gap: 6px; }.actor-search input { flex: 1; min-width: 0; height: 35px; padding: 6px 11px; border: 1px solid #d6e2f3; border-radius: 9px; background: #f9fbff; color: #28436b; font-size: .75rem; }.actor-search input::placeholder { color: #a6b5ca; }.actor-search input:focus,.filter-select select:focus,.limit-select select:focus,.search-box:focus-within { outline: none; border-color: #7ca3f1; box-shadow: 0 0 0 3px #3b6ef51f; background: #fff; }.toolbar-end { display: flex; align-items: center; gap: 7px; margin-left: auto; }.limit-select { display: inline-flex; align-items: center; gap: 5px; color: #8a9db9; font-size: .65rem; white-space: nowrap; }.limit-select select { height: 35px; padding: 4px 8px; border: 1px solid #d6e2f3; border-radius: 9px; background: #f9fbff; color: #506d9b; font-size: .7rem; }
.result-line { display: flex; align-items: center; justify-content: space-between; gap: 10px; min-height: 37px; padding: 11px 5px 7px; color: #8a9cb9; font-size: .68rem; }.result-line strong { color: #3f67ad; font-weight: 700; }
.event-list { display: grid; gap: 9px; transition: opacity .15s; }.event-list.dimmed { opacity: .58; pointer-events: none; }
.event-card { position: relative; display: grid; grid-template-columns: 80px minmax(0, 1fr); gap: 16px; padding: 17px 20px 16px; overflow: hidden; border: 1px solid #e1eaf7; border-radius: 16px; background: #fff; box-shadow: 0 8px 20px #2d56900b; transition: border-color .16s, box-shadow .16s, transform .16s; }.event-card::before { content: ''; position: absolute; left: 0; top: 16px; bottom: 16px; width: 3px; border-radius: 0 3px 3px 0; background: #57b78c; }.event-card[data-result="FAILED"]::before { background: #f0ac4d; }.event-card[data-result="DENIED"]::before { background: #e78370; }.event-card:hover { transform: translateY(-1px); border-color: #cddcf2; box-shadow: 0 13px 28px #2e559016; }
.event-time { padding: 1px 0 0; text-align: right; }.event-time strong { display: block; color: #2c4a78; font: 600 .85rem 'Segoe UI', sans-serif; letter-spacing: .01em; }.event-time small { display: block; margin-top: 3px; color: #94a6c0; font: .63rem 'Segoe UI', sans-serif; }
.event-main { min-width: 0; padding-left: 16px; border-left: 1px solid #edf2f9; }.event-heading { display: flex; flex-wrap: wrap; align-items: center; gap: 6px 9px; }.event-heading h2 { color: #263f66; font-size: .87rem; font-weight: 650; }.event-heading code { padding: 2px 6px; border-radius: 5px; background: #f1f6fd; color: #8197ba; font: .61rem ui-monospace, Consolas, monospace; }
.result-pill { display: inline-flex; align-items: center; gap: 5px; padding: 3px 8px; border-radius: 999px; background: #eaf8f1; color: #228867; font-size: .62rem; font-weight: 650; }.result-pill i { width: 5px; height: 5px; border-radius: 50%; background: currentColor; }.result-pill[data-result="FAILED"] { background: #fff3df; color: #bd821f; }.result-pill[data-result="DENIED"] { background: #ffede8; color: #bf5d4d; }.result-pill[data-result="SUCCESS"] { background: #eaf8f1; color: #228867; }
.event-reason { margin-top: 6px; color: #526b91; font-size: .78rem; line-height: 1.6; overflow-wrap: anywhere; }.event-meta { display: flex; flex-wrap: wrap; align-items: center; gap: 5px 17px; margin-top: 9px; color: #8a9cb9; font-size: .65rem; }.event-meta > span { display: inline-flex; align-items: center; gap: 4px; min-width: 0; }.event-meta svg { flex: none; width: 12px; height: 12px; fill: none; stroke: #96acd1; stroke-width: 1.7; stroke-linecap: round; stroke-linejoin: round; }.event-meta code { padding: 1px 5px; border-radius: 4px; background: #f3f7fd; color: #6d89b5; font: .61rem ui-monospace, Consolas, monospace; overflow-wrap: anywhere; }.request-ref { max-width: 100%; overflow-wrap: anywhere; }
.event-skeletons { display: grid; gap: 9px; }.event-skeletons div,.staff-skeletons div { height: 102px; border-radius: 16px; background: linear-gradient(100deg, #eaf1fc 30%, #f6faff 48%, #eaf1fc 66%); background-size: 250% 100%; animation: adm-shimmer 1.5s linear infinite; }
.blank-state { display: flex; flex-direction: column; align-items: center; padding: 46px 22px; border: 1px dashed #d5e2f4; border-radius: 20px; background: #fbfdff; text-align: center; }.blank-state > span { display: grid; place-items: center; width: 54px; height: 54px; border-radius: 17px; background: #eaf2ff; color: #6794ed; }.blank-state > span svg { width: 28px; height: 28px; fill: none; stroke: currentColor; stroke-width: 1.4; stroke-linecap: round; stroke-linejoin: round; }.blank-state h2 { margin-top: 15px; color: #385782; font: 700 1.05rem var(--serif); }.blank-state p { max-width: 390px; margin-top: 6px; color: #8a9cba; font-size: .75rem; line-height: 1.75; }.blank-state .btn { margin-top: 15px; }.blank-state.compact { border: 0; border-radius: 0; background: transparent; padding: 33px 20px; }

.staff-summary { display: grid; grid-template-columns: repeat(3, minmax(105px, .58fr)) minmax(280px, 1.35fr); gap: 11px; margin-bottom: 15px; }.staff-summary > div { display: flex; align-items: center; gap: 11px; min-width: 0; padding: 14px 16px; border: 1px solid #e0eaf7; border-radius: 16px; background: #fff; box-shadow: 0 8px 21px #2e549008; }.summary-icon { display: grid; place-items: center; flex: none; width: 35px; height: 35px; border-radius: 11px; }.summary-icon svg { width: 18px; height: 18px; fill: none; stroke: currentColor; stroke-width: 1.7; stroke-linecap: round; stroke-linejoin: round; }.summary-icon.blue { background: #e9f1ff; color: #4c80e9; }.summary-icon.green { background: #e1f6ef; color: #269d81; }.summary-icon.gray { background: #eef2f8; color: #7b8fae; }.staff-summary small { display: block; color: #8a9bb7; font-size: .63rem; line-height: 1.4; }.staff-summary strong { display: block; margin-top: 1px; color: #27436c; font: 700 1.34rem/1.2 Georgia, serif; }.staff-summary .summary-roles { flex-wrap: wrap; align-items: center; gap: 5px 11px; }.summary-roles > div { display: inline-flex; align-items: center; gap: 4px; color: #7187a8; font-size: .67rem; }.summary-roles b { color: #3f5986; font-weight: 700; }.role-dot { width: 6px; height: 6px; border-radius: 50%; }.role-dot.staff { background: #477df5; }.role-dot.agent { background: #18a998; }.role-dot.admin { background: #8366e8; }
.staff-toolbar { display: flex; flex-wrap: wrap; align-items: center; gap: 9px; margin-bottom: 10px; }.search-box { display: flex; align-items: center; gap: 7px; flex: 0 1 280px; min-width: 190px; height: 36px; padding: 0 11px; border: 1px solid #d6e2f3; border-radius: 10px; background: #fff; }.search-box svg { flex: none; width: 16px; height: 16px; fill: none; stroke: #8ea6ca; stroke-width: 1.7; stroke-linecap: round; }.search-box input { width: 100%; border: 0; outline: none; background: transparent; color: #2a456f; font-size: .74rem; }.search-box input::placeholder { color: #9baec8; }.filter-select { display: inline-flex; align-items: center; gap: 5px; color: #8498b8; font-size: .66rem; }.filter-select select { height: 36px; padding: 4px 8px; border: 1px solid #d6e2f3; border-radius: 9px; background: #fff; color: #506d9b; font-size: .7rem; }.clear-filter { padding: 4px; }.match-count { margin-left: auto; color: #8b9db9; font-size: .67rem; }.match-count strong { color: #3e64a8; }
.staff-board { border: 1px solid #e0eaf7; border-radius: 18px; background: #fff; box-shadow: 0 11px 28px #2e54900b; overflow: hidden; }.staff-grid { display: grid; grid-template-columns: minmax(190px, 1.22fr) minmax(97px, .62fr) minmax(180px, 1.32fr) minmax(75px, .45fr) 137px; align-items: center; gap: 10px; padding: 11px 17px; }.staff-head { background: #f6f9fe; color: #8b9db8; font-size: .62rem; font-weight: 600; letter-spacing: .03em; }.staff-row { min-height: 72px; border-top: 1px solid #eef3fa; transition: background .15s; }.staff-row:hover { background: #fbfdff; }.staff-row.inactive { background: #fcfdff; }.staff-row.inactive .staff-user strong,.staff-row.inactive .dept-cell,.staff-row.inactive .role-cell { opacity: .62; }
.staff-user { display: flex; align-items: center; gap: 10px; min-width: 0; }.user-avatar { display: grid; place-items: center; flex: none; width: 35px; height: 35px; border-radius: 11px; background: #e8f1ff; color: #3c6fd8; font: 700 .86rem var(--serif); }.user-avatar[data-role="AGENT"] { background: #e2f6f1; color: #1f9683; }.user-avatar[data-role="ADMIN"] { background: #ede9ff; color: #7254d8; }.staff-user > span:last-child { min-width: 0; }.staff-user strong { display: flex; align-items: center; flex-wrap: wrap; gap: 5px; color: #29456e; font-size: .77rem; font-weight: 650; }.staff-user strong em { padding: 1px 5px; border-radius: 4px; background: #eaf2ff; color: #527bc8; font-size: .55rem; font-style: normal; font-weight: 600; }.staff-user small { display: block; overflow: hidden; margin-top: 3px; color: #899dbb; font-size: .63rem; text-overflow: ellipsis; white-space: nowrap; }
.role-badge { display: inline-flex; align-items: center; gap: 5px; padding: 4px 8px; border-radius: 8px; background: #edf4ff; color: #3f70c7; font-size: .66rem; font-weight: 600; white-space: nowrap; }.role-badge i { width: 5px; height: 5px; border-radius: 50%; background: currentColor; }.role-badge[data-role="AGENT"] { background: #e7f8f3; color: #288e7c; }.role-badge[data-role="ADMIN"] { background: #f0ecff; color: #7656cf; }
.dept-cell { display: flex; flex-wrap: wrap; gap: 4px; min-width: 0; }.dept-tag { padding: 3px 6px; border: 1px solid #e0ebfa; border-radius: 6px; background: #f7faff; color: #617ca6; font-size: .62rem; line-height: 1.3; }.not-applicable { color: #8b9dba; font-size: .67rem; }.dash { color: #b2bfd3; font-size: .66rem; }.status-badge { display: inline-flex; align-items: center; gap: 5px; color: #278a71; font-size: .67rem; font-weight: 600; white-space: nowrap; }.status-badge i { width: 6px; height: 6px; border-radius: 50%; background: #2bb28f; box-shadow: 0 0 0 3px #2bb28f18; }.status-badge[data-on="false"] { color: #8a9bb6; }.status-badge[data-on="false"] i { background: #a9b6cb; box-shadow: 0 0 0 3px #a9b6cb1c; }
.row-actions { display: flex; justify-content: flex-end; gap: 6px; }.row-btn { min-height: 29px; padding: 4px 10px; border: 1px solid #d8e4f5; border-radius: 8px; background: #fff; color: #5374a8; font-size: .68rem; font-weight: 600; white-space: nowrap; }.row-btn:hover:enabled { border-color: #99b9ee; background: #f5f9ff; color: #2d60cc; }.row-btn.disable { color: #b5786a; border-color: #f1d9d1; }.row-btn.disable:hover:enabled { color: #aa4f3c; border-color: #eab5a6; background: #fff7f4; }.row-btn.enable { color: #278b74; border-color: #c6e9df; background: #f7fdfb; }.row-btn.enable:hover:enabled { color: #147560; border-color: #95dac7; background: #effcf7; }.row-btn:disabled { background: #f8fafd; color: #a9b8cf; border-color: #e5edf7; }
.staff-skeletons { display: grid; gap: 1px; padding: 12px 16px; }.staff-skeletons div { height: 58px; border-radius: 11px; }
.policy-note { display: flex; align-items: flex-start; gap: 7px; margin-top: 13px; padding: 0 5px; color: #8b9db9; font-size: .66rem; line-height: 1.7; }.policy-note svg { flex: none; width: 14px; height: 14px; margin-top: 3px; fill: none; stroke: #7295cd; stroke-width: 1.6; stroke-linecap: round; stroke-linejoin: round; }
@keyframes adm-shimmer { to { background-position: -250% 0; } }

.veil { position: fixed; inset: 0; z-index: 100; display: grid; place-items: center; padding: 18px; background: #15274766; backdrop-filter: blur(5px); overflow-y: auto; }.sheet { width: min(100%, 650px); max-height: 94svh; overflow: auto; padding: 25px 28px 24px; border: 1px solid #e2ebf8; border-radius: 22px; background: #fff; box-shadow: 0 32px 90px #13244955; }.sheet-head { display: flex; align-items: center; gap: 11px; margin-bottom: 10px; }.sheet-icon { display: grid; place-items: center; flex: none; width: 40px; height: 40px; border-radius: 12px; background: linear-gradient(135deg, #eaf3ff, #dfeaff); color: #3e73e4; }.sheet-icon svg { width: 21px; height: 21px; fill: none; stroke: currentColor; stroke-width: 1.6; stroke-linecap: round; stroke-linejoin: round; }.sheet-kicker { color: #7f98be; font-size: .55rem; font-weight: 650; letter-spacing: .14em; }.sheet-head h2 { margin-top: 1px; color: #1c365e; font: 700 1.32rem/1.35 var(--serif); }.sheet-close { display: grid; place-items: center; flex: none; width: 30px; height: 30px; margin-left: auto; border: 1px solid #e0e9f6; border-radius: 9px; background: #f8fbff; color: #6d86ad; font-size: 1.1rem; line-height: 1; }.sheet-close:hover { background: #edf4ff; color: #355fba; }.sheet-hint { margin: 2px 0 4px; color: #7d91b1; font-size: .74rem; line-height: 1.7; }
.pair { display: grid; grid-template-columns: 1fr 1fr; gap: 13px; }.sheet label { display: block; margin: 13px 0 5px; color: #3b547c; font-size: .76rem; font-weight: 650; }.sheet input,.sheet select { width: 100%; height: 39px; padding: 8px 11px; border: 1px solid #d4e0f2; border-radius: 9px; background: #fbfdff; color: #203c66; font-size: .8rem; }.sheet input::placeholder { color: #a6b5ca; }.sheet input:disabled,.sheet select:disabled { background: #f1f5fb; color: #8396b4; }.sheet input:focus,.sheet select:focus { outline: none; border-color: #73a0f2; background: #fff; box-shadow: 0 0 0 3px #3b6ef51d; }.field-hint { display: block; margin-top: 5px; color: #99aac3; font-size: .62rem; }.role-hint { display: flex; align-items: flex-start; gap: 7px; margin-top: 12px; padding: 9px 11px; border-radius: 10px; background: #f3f8ff; color: #657fa9; font-size: .7rem; line-height: 1.65; }.role-hint svg,.self-note svg { flex: none; width: 14px; height: 14px; margin-top: 3px; fill: none; stroke: #668bc8; stroke-width: 1.7; stroke-linecap: round; stroke-linejoin: round; }
.sheet .dept-label { margin-top: 15px; }.dept-label small { margin-left: 4px; color: #8da0bc; font-weight: 400; font-size: .65rem; }.dept-options { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; margin-top: 8px; }.sheet .dept-check { display: flex; align-items: center; gap: 7px; margin: 0; padding: 8px 10px; border: 1px solid #dce8f7; border-radius: 9px; background: #fbfdff; color: #5d769d; font-size: .73rem; font-weight: 500; cursor: pointer; }.dept-check input { position: absolute; opacity: 0; pointer-events: none; }.checkmark { display: grid; place-items: center; flex: none; width: 16px; height: 16px; border: 1px solid #bdd0ed; border-radius: 5px; background: #fff; color: transparent; }.checkmark svg { width: 12px; height: 12px; fill: none; stroke: currentColor; stroke-width: 2.4; stroke-linecap: round; stroke-linejoin: round; }.dept-check.checked { border-color: #93b6f3; background: #edf5ff; color: #315fc0; }.dept-check.checked .checkmark { border-color: #4d82ed; background: #4d82ed; color: #fff; }.sheet .status-check { display: flex; align-items: center; gap: 9px; margin-top: 15px; padding: 10px 11px; border: 1px solid #e0eaf6; border-radius: 10px; background: #fbfdff; cursor: pointer; }.status-check input { position: absolute; opacity: 0; pointer-events: none; }.switch-ui { position: relative; flex: none; width: 34px; height: 20px; border-radius: 999px; background: #c7d4e7; transition: background .15s; }.switch-ui::after { content: ''; position: absolute; top: 3px; left: 3px; width: 14px; height: 14px; border-radius: 50%; background: #fff; box-shadow: 0 1px 3px #24436f33; transition: transform .15s; }.status-check input:checked + .switch-ui { background: #3e7cea; }.status-check input:checked + .switch-ui::after { transform: translateX(14px); }.status-check input:disabled + .switch-ui { opacity: .55; }.status-check > span:last-child { min-width: 0; }.status-check strong { display: block; color: #38547e; font-size: .73rem; }.status-check small { display: block; color: #8c9eb9; font-size: .64rem; font-weight: 400; line-height: 1.5; }.self-note { display: flex; align-items: flex-start; gap: 7px; margin-top: 10px; color: #6e88ae; font-size: .68rem; line-height: 1.65; }.form-error { display: flex; align-items: flex-start; gap: 7px; margin-top: 12px; padding: 9px 11px; border: 1px solid #f3c8c0; border-radius: 9px; background: #fff5f4; color: #a54a3b; font-size: .72rem; line-height: 1.6; }.form-error svg { flex: none; width: 15px; height: 15px; margin-top: 2px; fill: none; stroke: currentColor; stroke-width: 1.7; stroke-linecap: round; }.sheet-actions { display: flex; justify-content: flex-end; gap: 8px; margin-top: 18px; padding-top: 14px; border-top: 1px solid #edf2f9; }.sheet-actions .btn { min-width: 78px; }

@media (max-width: 1180px) and (min-width: 941px) { .admin-workspace { grid-template-columns: 230px minmax(0, 1fr); }.admin-main { padding-inline: 30px; }.admin-rail { padding-inline: 14px; }.admin-rail .brand { gap: 8px; padding-inline: 4px; font-size: .97rem; }.admin-workspace .admin-rail nav button { gap: 8px; padding-inline: 10px; }.nav-copy small { font-size: .56rem; }.staff-summary { grid-template-columns: repeat(3, minmax(95px, .6fr)) minmax(240px, 1.25fr); } }
@media (max-width: 1040px) { .staff-grid { grid-template-columns: minmax(170px, 1.1fr) 94px minmax(150px, 1.2fr) 82px 132px; gap: 7px; padding-inline: 13px; }.staff-summary { grid-template-columns: repeat(3, 1fr); }.staff-summary .summary-roles { grid-column: 1 / -1; }.page-head { align-items: flex-start; flex-direction: column; gap: 14px; }.head-actions { justify-content: flex-start; } }
@media (max-width: 940px) { .admin-workspace { display: block; }.admin-rail { position: sticky; top: 0; z-index: 50; display: grid; grid-template-columns: auto minmax(0, 1fr) auto; align-items: center; gap: 12px; width: 100%; height: auto; padding: 11px 18px; overflow: hidden; border-right: 0; border-radius: 0 0 18px 18px; box-shadow: 0 8px 24px #2a4a8420; }.admin-rail .brand { gap: 8px; padding: 0; font-size: 1rem; }.brand-sub,.rail-caption,.admin-ident { display: none; }.admin-workspace .admin-rail nav { flex-direction: row; justify-content: center; gap: 3px; min-width: 0; margin: 0; }.admin-workspace .admin-rail nav button { flex: 0 1 auto; width: auto; gap: 6px; padding: 8px 11px; border-radius: 10px; white-space: nowrap; }.admin-rail .nav-icon { width: 26px; height: 26px; border-radius: 8px; background: transparent; }.admin-rail .nav-icon svg { width: 17px; height: 17px; }.nav-copy small { display: none; }.nav-copy strong { font-size: .77rem; }.admin-workspace .admin-rail .account { gap: 3px; margin: 0; padding: 0; border: 0; }.admin-workspace .admin-rail .account .avatar { width: 31px; height: 31px; border-radius: 10px; font-size: .85rem; }.account-copy { display: none; }.admin-workspace .admin-rail .account .logout-btn { padding: 6px; }.admin-workspace .admin-rail .account .logout-btn span { display: none; }.admin-main { padding: 0 22px 48px; }.admin-topbar { min-height: 55px; }.staff-board { overflow-x: auto; }.staff-grid { min-width: 800px; } }
@media (max-width: 760px) { .staff-summary { grid-template-columns: repeat(3, 1fr); gap: 8px; }.staff-summary > div { padding: 11px 9px; gap: 6px; border-radius: 13px; }.summary-icon { width: 29px; height: 29px; border-radius: 9px; }.staff-summary strong { font-size: 1.12rem; }.staff-summary small { font-size: .58rem; }.summary-roles { padding: 11px 13px !important; }.staff-toolbar .search-box { flex: 1 1 100%; max-width: none; }.match-count { margin-left: 0; }.staff-board { overflow: visible; border: 0; border-radius: 0; background: transparent; box-shadow: none; }.staff-head { display: none; }.staff-grid { width: 100%; min-width: 0; }.staff-row { display: grid; grid-template-areas: "user status" "role role" "depts depts" "actions actions"; grid-template-columns: minmax(0, 1fr) auto; gap: 7px 8px; min-height: 0; margin-bottom: 9px; padding: 15px 14px; border: 1px solid #e1eaf7; border-radius: 16px; background: #fff; box-shadow: 0 8px 20px #2d56900b; }.staff-row.inactive { background: #fbfcfe; }.staff-user { grid-area: user; min-width: 0; }.status-cell { grid-area: status; align-self: start; justify-self: end; padding-top: 5px; }.role-cell { grid-area: role; padding-left: 45px; margin-top: -7px; }.dept-cell { grid-area: depts; justify-content: flex-start; align-self: center; padding-left: 45px; }.dept-cell .not-applicable { text-align: left; }.row-actions { grid-area: actions; justify-content: flex-end; padding-top: 9px; border-top: 1px dashed #e8eef7; }.row-btn { min-width: 58px; min-height: 31px; }.staff-skeletons { padding: 0; }.staff-skeletons div { height: 112px; margin-bottom: 9px; }.event-card { grid-template-columns: 1fr; gap: 8px; padding: 15px 15px 14px 17px; }.event-time { display: flex; align-items: baseline; gap: 7px; padding: 0; text-align: left; }.event-time small { margin: 0; }.event-main { padding-left: 0; border-left: 0; }.event-heading code { display: none; }.event-meta { gap: 5px 10px; }.request-ref { flex-basis: 100%; }.event-reason { font-size: .76rem; } }
@media (max-width: 680px) { .admin-rail { grid-template-columns: minmax(0, 1fr) auto; gap: 8px 10px; padding: 10px 13px 8px; border-radius: 0 0 16px 16px; }.admin-rail .brand { font-size: .94rem; padding-bottom: 2px; }.admin-rail .brand .mark { width: 23px; height: 23px; transform: scale(.88); transform-origin: left center; }.admin-workspace .admin-rail nav { grid-column: 1 / -1; grid-row: 2; justify-content: stretch; gap: 2px; }.admin-workspace .admin-rail nav button { flex: 1 1 0; justify-content: center; gap: 3px; padding: 8px 3px; border-radius: 9px; }.admin-rail .nav-icon { display: none; }.nav-copy { flex: 0 1 auto; }.admin-main { padding: 0 14px 38px; }.admin-topbar { min-height: 48px; }.admin-topbar .breadcrumb { gap: 5px; font-size: .68rem; }.topbar-right { gap: 6px; font-size: .61rem; }.topbar-date { display: none; }.online-indicator { padding: 3px 8px; }.page { padding-top: 23px; }.page-head { margin-bottom: 17px; gap: 12px; }.page-head h1 { font-size: 2.15rem; }.page-head p:not(.page-kicker) { font-size: .76rem; }.head-actions { width: 100%; }.head-actions .btn { flex: 1; padding-inline: 8px; font-size: .72rem; }.audit-toolbar { padding: 12px; gap: 11px; }.audit-toolbar .segmented { width: 100%; }.segmented button { flex: 1; min-width: 0; padding-inline: 6px; }.actor-search { min-width: 0; flex-basis: 100%; max-width: none; }.toolbar-end { margin-left: 0; width: 100%; justify-content: space-between; }.event-card { padding: 14px 13px 13px 16px; }.event-meta .request-ref { display: none; }.event-heading h2 { font-size: .82rem; }.result-line { padding-inline: 1px; } }
@media (max-width: 520px) { .staff-summary { grid-template-columns: repeat(3, 1fr); }.staff-summary > div { flex-direction: column; align-items: flex-start; gap: 5px; }.staff-summary .summary-roles { flex-direction: row; align-items: center; }.staff-toolbar { gap: 7px; }.filter-select { flex: 1 1 40%; }.filter-select select { flex: 1; width: 100%; }.match-count { flex-basis: 100%; order: 6; }.sheet { padding: 21px 18px 19px; border-radius: 18px; }.pair { grid-template-columns: 1fr; gap: 0; }.dept-options { grid-template-columns: 1fr; }.sheet-actions { position: sticky; bottom: -19px; padding: 12px 0 5px; background: #fff; }.sheet-actions .btn { flex: 1; }.role-hint { margin-top: 10px; } }
@media (prefers-reduced-motion: reduce) { .event-skeletons div,.staff-skeletons div { animation: none; }.btn,.event-card { transition: none; } }
</style>
