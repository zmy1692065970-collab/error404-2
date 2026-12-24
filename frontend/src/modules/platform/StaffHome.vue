<script setup>
import { computed, onMounted, ref } from 'vue'
import { acceptTicket, getTicket, listDepartmentTickets, sendTicketMessage } from '../tickets/module.js'

const props = defineProps({ identity: Object })
const emit = defineEmits(['logout'])

const ROLE_LABELS = { AGENT: '人工客服', ADMIN: '系统管理员', STAFF: '知识维护工作人员' }
const roleLabel = computed(() => ROLE_LABELS[props.identity?.role] || props.identity?.role || '')
const initial = computed(() => (props.identity?.name || props.identity?.username || '?').slice(0, 1))
const isAgent = computed(() => props.identity?.role === 'AGENT')
const isAdmin = computed(() => props.identity?.role === 'ADMIN')

const tickets = ref([])
const loading = ref(false), loaded = ref(false), error = ref('')
const activeTicket = ref(null), messages = ref([]), replyDraft = ref(''), ticketBusy = ref(false), ticketError = ref('')
const pendingCount = computed(() => tickets.value.filter(ticket => ticket.status === '待受理').length)
const selectedDepartment = ref('')
const pendingOnly = ref(false)
const hasFilter = computed(() => Boolean(selectedDepartment.value) || pendingOnly.value)
const filteredTickets = computed(() => tickets.value.filter(ticket =>
  (!selectedDepartment.value || ticket.department === selectedDepartment.value)
  && (!pendingOnly.value || ticket.status === '待受理')
))
const filterDescription = computed(() => [selectedDepartment.value, pendingOnly.value ? '待受理' : ''].filter(Boolean).join(' · '))
const timeFormat = new Intl.DateTimeFormat('zh-CN', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false })

async function loadTickets() {
  if (loading.value) return
  loading.value = true; error.value = ''
  try {
    tickets.value = await listDepartmentTickets()
  } catch (failure) {
    if (failure.status !== 401) error.value = failure.message || '暂时无法读取咨询单，请稍后重试。'
  } finally {
    loading.value = false; loaded.value = true
  }
}
function formatTime(value) {
  const date = value ? new Date(value) : null
  return date && !Number.isNaN(date.getTime()) ? timeFormat.format(date) : '—'
}
function shortId(id) {
  return String(id || '').slice(0, 8).toUpperCase()
}
function statusTone(status) {
  if (status === '已撤销') return 'withdrawn'
  if (status === '已关闭' || status === '已解决' || status === '已完成') return 'done'
  if (status === '已受理' || status === '处理中' || status === '已回复') return 'active'
  return 'waiting'
}
function canReply(status) {
  return status === '处理中' || status === '已回复'
}
function replyPlaceholder(ticket) {
  if (ticket.status === '待受理') return '请先受理咨询单，再回复学生。'
  if (ticket.status === '已关闭') return '咨询单已关闭，学生重新开启后才能继续回复。'
  if (ticket.status === '已撤销') return '学生已撤销咨询，无需继续回复。'
  return '说明处理结果或需要学生补充的信息…'
}
function toggleDepartment(department) {
  selectedDepartment.value = selectedDepartment.value === department ? '' : department
}
function togglePendingOnly() {
  pendingOnly.value = !pendingOnly.value
}
function showAllTickets() {
  selectedDepartment.value = ''
  pendingOnly.value = false
}

async function openTicket(ticket) {
  if (ticketBusy.value) return
  ticketBusy.value = true; ticketError.value = ''
  try {
    const detail = await getTicket(ticket.id)
    activeTicket.value = detail.ticket; messages.value = detail.messages
    replyDraft.value = ''
  } catch (failure) {
    ticketError.value = failure.message || '暂时无法读取咨询单，请稍后重试。'
  } finally { ticketBusy.value = false }
}
function closeDetail() {
  if (ticketBusy.value) return
  activeTicket.value = null; messages.value = []; ticketError.value = ''
}
async function refreshActive() {
  if (!activeTicket.value) return
  const detail = await getTicket(activeTicket.value.id)
  activeTicket.value = detail.ticket; messages.value = detail.messages
  const index = tickets.value.findIndex(item => item.id === detail.ticket.id)
  if (index >= 0) tickets.value.splice(index, 1, detail.ticket)
}
async function ticketAction(action) {
  if (!activeTicket.value || ticketBusy.value) return
  ticketBusy.value = true; ticketError.value = ''
  try { await action() } catch (failure) {
    ticketError.value = failure.message || '操作未成功，请稍后重试。'
  } finally { ticketBusy.value = false }
}
function accept() {
  ticketAction(async () => {
    await acceptTicket(activeTicket.value.id)
    await refreshActive()
  })
}
function sendReply() {
  const body = replyDraft.value.trim()
  if (!body) return
  ticketAction(async () => {
    await sendTicketMessage(activeTicket.value.id, body)
    replyDraft.value = ''
    await refreshActive()
  })
}

onMounted(() => {
  if (isAgent.value) loadTickets()
})
</script>

<template>
  <div class="workspace">
    <aside class="rail">
      <div class="brand"><span class="mark" aria-hidden="true"><i></i><i></i><i></i></span>人工客服</div>
      <nav aria-label="人工客服导航">
        <button type="button" aria-current="page"><span class="nav-icon" aria-hidden="true">✉</span>咨询单</button>
      </nav>
      <div class="agent-ident">
        <small>当前身份</small>
        <p><b>{{ identity.name }}</b> · {{ roleLabel }}</p>
        <p class="hint">仅能查看并处理授权部门的学生咨询单。</p>
      </div>
      <div class="account">
        <span class="avatar" aria-hidden="true">{{ initial }}</span>
        <div><small>{{ roleLabel }}</small><strong>{{ identity.username }}</strong></div>
        <button type="button" @click="emit('logout')">退出</button>
      </div>
    </aside>

    <main class="desk">
      <div class="breadcrumb">人工客服 <span>/</span> 咨询单</div>
      <div class="intro">
        <h1 id="staff-ticket-title">部门咨询单</h1>
        <p>查看并回复授权部门内学生提交的咨询单。</p>
      </div>
      <template v-if="isAgent">
        <section class="agent-summary" aria-label="客服工作台概览">
          <div class="agent-depts">
            <p>授权部门 <span class="filter-hint">点击筛选</span></p>
            <ul class="dept-list">
              <li v-for="dept in identity.departments" :key="dept">
                <button type="button" class="dept-chip" :class="{ active: selectedDepartment === dept }" :aria-pressed="selectedDepartment === dept" :title="selectedDepartment === dept ? '再次点击取消筛选' : `只看${dept}的咨询单`" @click="toggleDepartment(dept)">{{ dept }}</button>
              </li>
              <li v-if="!identity.departments?.length" class="muted">尚未授权任何部门</li>
            </ul>
          </div>
          <div class="agent-stats">
            <button type="button" class="stat-card" :class="{ active: pendingOnly }" :aria-pressed="pendingOnly" :title="pendingOnly ? '再次点击取消待受理筛选' : '只看待受理的咨询单'" @click="togglePendingOnly">
              <strong>{{ pendingCount }}</strong><span>待受理</span>
            </button>
            <button type="button" class="stat-card" :class="{ active: !hasFilter }" :aria-pressed="!hasFilter" title="查看全部授权部门的咨询单" @click="showAllTickets">
              <strong>{{ tickets.length }}</strong><span>全部咨询单</span>
            </button>
          </div>
        </section>

        <section class="ticket-panel" aria-labelledby="staff-ticket-title">
          <header class="ticket-panel-head">
            <div>
              <p class="panel-kicker">人工咨询</p>
              <p>仅显示当前账号授权部门内，学生提交的咨询单。</p>
            </div>
            <button type="button" class="refresh" :disabled="loading" @click="loadTickets">{{ loading ? '读取中…' : '刷新' }}</button>
          </header>
          <div v-if="tickets.length && !error" class="filter-bar" aria-live="polite">
            <p v-if="hasFilter">当前筛选：<strong>{{ filterDescription }}</strong><span> · {{ filteredTickets.length }} 条咨询单</span></p>
            <p v-else>点击上方<span class="filter-hint">授权部门</span>或统计卡片，可筛选查看对应咨询单。</p>
            <button v-if="hasFilter" type="button" class="panel-link" @click="showAllTickets">清除筛选</button>
          </div>

          <p v-if="error" class="panel-error" role="alert">
            {{ error }}
            <button type="button" class="panel-link" @click="loadTickets">重新加载</button>
          </p>

          <p v-if="!identity.departments?.length && loaded && !error" class="panel-empty">
            当前账号还没有授权部门。请让系统管理员在「系统管理」中分配承接部门。
          </p>
          <p v-else-if="loading && !tickets.length" class="panel-state">正在读取指定部门的咨询单…</p>
          <div v-else-if="!tickets.length && loaded && !error" class="panel-empty">
            <span aria-hidden="true">✉</span>
            <strong>授权部门还没有咨询单</strong>
            <p>学生提交咨询后，会按所选承接部门出现在这里。</p>
          </div>
          <div v-else-if="tickets.length && !filteredTickets.length" class="panel-empty">
            <span aria-hidden="true">✉</span>
            <strong>当前筛选下没有咨询单</strong>
            <p>「{{ filterDescription }}」暂时没有匹配记录，可以切换其他部门或状态。</p>
            <button type="button" class="filter-reset" @click="showAllTickets">查看全部咨询单</button>
          </div>

          <div v-else-if="filteredTickets.length" class="staff-ticket-list">
            <article v-for="ticket in filteredTickets" :key="ticket.id" class="staff-ticket">
              <div class="ticket-top">
                <span class="ticket-status" :class="statusTone(ticket.status)">{{ ticket.status }}</span>
                <time :datetime="ticket.createdAt">{{ formatTime(ticket.createdAt) }}</time>
              </div>
              <p class="ticket-dept">{{ ticket.department }}</p>
              <h3>{{ ticket.text }}</h3>
              <p v-if="ticket.lastMessage" class="ticket-preview"><span>{{ ticket.lastMessageBy === 'AGENT' ? '客服' : '学生' }}：</span>{{ ticket.lastMessage }}</p>
              <footer>咨询单编号 {{ shortId(ticket.id) }}<button type="button" class="ticket-open" :disabled="ticketBusy" @click="openTicket(ticket)">查看对话 / 回复 →</button></footer>
            </article>
          </div>
        </section>

        <div v-if="activeTicket" class="ticket-modal" role="dialog" aria-modal="true" aria-labelledby="staff-ticket-dialog-title" @click.self="closeDetail">
          <section class="ticket-dialog">
            <header class="dialog-head">
              <div>
                <p class="dialog-kicker">{{ activeTicket.department }} · 咨询单 {{ shortId(activeTicket.id) }}</p>
                <h2 id="staff-ticket-dialog-title">{{ activeTicket.text }}</h2>
                <p class="dialog-meta"><span class="ticket-status" :class="statusTone(activeTicket.status)">{{ activeTicket.status }}</span><span>{{ formatTime(activeTicket.createdAt) }}</span></p>
              </div>
              <button type="button" class="dialog-close" aria-label="关闭" :disabled="ticketBusy" @click="closeDetail">×</button>
            </header>
            <p v-if="ticketError" role="alert" class="dialog-error">{{ ticketError }}</p>
            <div class="dialog-messages" aria-live="polite">
              <p v-if="!messages.length" class="dialog-empty">还没有对话。可以先受理，再回复学生。</p>
              <article v-for="m in messages" :key="m.id" class="dialog-message" :class="m.authorKind === 'AGENT' ? 'from-agent' : 'from-student'">
                <header><strong>{{ m.authorKind === 'AGENT' ? `${m.authorName || '客服'} · 客服` : '学生' }}</strong><time :datetime="m.createdAt">{{ formatTime(m.createdAt) }}</time></header>
                <p>{{ m.body }}</p>
              </article>
            </div>
            <div v-if="activeTicket.status === '待受理'" class="dialog-actions">
              <button type="button" class="dialog-btn primary" :disabled="ticketBusy" @click="accept">受理咨询单</button>
            </div>
            <form class="dialog-composer" @submit.prevent="sendReply">
              <label for="staff-ticket-reply">回复学生</label>
              <textarea id="staff-ticket-reply" v-model="replyDraft" :disabled="ticketBusy || !canReply(activeTicket.status)" maxlength="1000" rows="2" :placeholder="replyPlaceholder(activeTicket)"></textarea>
              <div class="dialog-composer-foot">
                <small>{{ replyDraft.length }} / 1000</small>
                <button type="submit" class="dialog-send" :disabled="ticketBusy || !replyDraft.trim() || !canReply(activeTicket.status)">{{ ticketBusy ? '发送中…' : '发送回复' }}</button>
              </div>
            </form>
          </section>
        </div>
      </template>

      <section v-else-if="isAdmin" class="staff-block">
        <h2>技术审计</h2>
        <p class="staff-note">
          管理员可查询全局审计事件（<code>GET /api/v1/platform/audit-events</code>），
          默认只含主体、动作、对象、结果、时间与请求标识，不含对话正文。
          管理员的技术权限不自动等于业务数据权限：知识运营台与咨询单需要对应的知识维护 / 客服角色。
        </p>
      </section>

      <section v-else class="staff-block">
        <p class="staff-note">
          当前身份（{{ identity.username }}）没有可进入的工作台，请使用知识维护工作人员账号进入知识运营台。
        </p>
      </section>

    </main>
  </div>
</template>

<style scoped>
.agent-ident { margin-top:auto; padding-top:18px; border-top:1px solid #e3ebf7 }
.agent-ident small { display:block; color:#7c8aa6; font-size:.72rem; letter-spacing:.08em; margin-bottom:8px }
.agent-ident p { margin:0; color:#1c2b4a; font-size:.92rem }
.agent-ident .hint { margin-top:8px; color:#7c8aa6; font-size:.72rem; line-height:1.55 }
.agent-summary { display: flex; align-items: center; justify-content: space-between; gap: 22px; padding: 20px 24px; margin-bottom: 18px; background: #fff; border: 1px solid #e3ebf7; border-radius: 16px; box-shadow: 0 8px 24px #2b4a7a0d }
.agent-depts { min-width: 0 }
.agent-depts>p, .panel-kicker { margin: 0 0 4px; color: #8a98b2; font-size: .72rem; font-weight: 650; letter-spacing: .08em }
.filter-hint { margin-left: 4px; color: #3b6ef5; font-size: .68rem; font-weight: 500; letter-spacing: 0 }
.dept-list { list-style: none; display: flex; flex-wrap: wrap; gap: 7px; padding: 0; margin: 0 }
.dept-list li { display: flex }
.dept-chip { background: #edf3ff; color: #2f5fc8; border: 1px solid #d5e2ff; border-radius: 999px; padding: 4px 11px; font-size: .79rem; font-weight: 600; cursor: pointer; transition: background-color .16s ease, border-color .16s ease, color .16s ease, box-shadow .16s ease }
.dept-chip:hover { background: #e2ecff; border-color: #9dbbf9 }
.dept-chip.active { background: #3b6ef5; border-color: #3b6ef5; color: #fff; box-shadow: 0 3px 9px #3b6ef540 }
.dept-chip:focus-visible, .stat-card:focus-visible, .filter-reset:focus-visible { outline: 2px solid #3b6ef5; outline-offset: 2px }
.muted { background: #f2f4f8 !important; color: #8a98b2 !important; border-color: #e4e9f2 !important }
.agent-stats { display: flex; gap: 10px; flex: none }
.stat-card { display: flex; flex-direction: column; align-items: center; justify-content: center; min-width: 82px; padding: 8px 13px; border: 1px solid #e4ecf8; border-radius: 12px; background: #fbfcff; cursor: pointer; transition: background-color .16s ease, border-color .16s ease, box-shadow .16s ease }
.stat-card:hover { border-color: #9dbbf9; background: #f4f8ff }
.stat-card.active { border-color: #7da4f8; background: #edf4ff; box-shadow: 0 4px 12px #3b6ef51f }
.stat-card.active span { color: #2f5fc8; font-weight: 650 }
.agent-stats strong { color: #16233f; font: 650 1.25rem/1.3 var(--serif) }
.agent-stats span { color: #8a98b2; font-size: .7rem }
.ticket-panel { padding: clamp(20px, 2.6vw, 30px); background: #fff; border: 1px solid #e3ebf7; border-radius: 18px; box-shadow: 0 12px 34px #2b4a7a12 }
.ticket-panel-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 18px; padding-bottom: 16px; border-bottom: 1px solid #eef2f9 }
.ticket-panel-head p:last-child { margin: 6px 0 0; color: #8a98b2; font-size: .8rem }
.filter-bar { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 8px; padding: 11px 2px 0; color: #7b8ba7; font-size: .78rem }
.filter-bar p { margin: 0 }
.filter-bar strong { color: #2f5fc8; font-weight: 650 }
.filter-bar .filter-hint { margin: 0 2px }
.refresh { flex: none; border: 1px solid #d7e2f4; background: #fff; color: #3b6ef5; border-radius: 9px; padding: 7px 15px; font-size: .8rem; font-weight: 600 }
.refresh:hover:enabled { border-color: #9cb8f5; background: #f4f8ff }
.panel-error { margin: 16px 0 0; padding: 10px 12px; border: 1px solid #f3c2bc; border-radius: 9px; background: #fdf3f2; color: #b42318; font-size: .82rem }
.panel-link { border: 0; background: transparent; color: #3b6ef5; font-weight: 650; font-size: .82rem }
.panel-state { margin: 20px 0 4px; color: #8a98b2; font-size: .84rem }
.panel-empty { display: flex; flex-direction: column; align-items: center; gap: 5px; padding: 38px 12px 22px; text-align: center; color: #8a98b2; font-size: .82rem; line-height: 1.7 }
.panel-empty>span { display: grid; place-items: center; width: 46px; height: 46px; margin-bottom: 4px; border: 1px solid #dce7f7; border-radius: 15px; background: linear-gradient(135deg, #f2f6ff, #f7f3ff); color: #7d95c4; font-size: 1.15rem }
.panel-empty strong { color: #33446a; font-size: .9rem; font-weight: 650 }
.panel-empty p { margin: 0 }
.filter-reset { margin-top: 8px; padding: 7px 15px; border: 1px solid #b9cffb; border-radius: 9px; background: #f4f8ff; color: #2f5fc8; font-size: .78rem; font-weight: 600; cursor: pointer }
.filter-reset:hover { border-color: #7ea6f8; background: #eaf2ff }
.staff-ticket-list { display: grid; gap: 12px; margin-top: 16px }
.staff-ticket { padding: 17px 19px; border: 1px solid #e4ecf8; border-radius: 14px; background: #fbfcff }
.ticket-top { display: flex; align-items: center; justify-content: space-between; gap: 10px }
.ticket-status { display: inline-flex; align-items: center; gap: 5px; padding: 3px 9px; border-radius: 999px; font-size: .7rem; font-weight: 650; line-height: 1.4 }
.ticket-status::before { content: ''; width: 5px; height: 5px; border-radius: 50%; background: currentColor }
.ticket-status.waiting { color: #a15f08; background: #fff4e2; border: 1px solid #f5dcb8 }
.ticket-status.active { color: #2f62d4; background: #edf3ff; border: 1px solid #d4e2ff }
.ticket-status.done { color: #217a50; background: #ecf9f1; border: 1px solid #c7ebd6 }
.ticket-status.withdrawn { color: #667085; background: #f2f4f7; border: 1px solid #dfe3e8 }
.ticket-top time { color: #9aa7bd; font-size: .72rem }
.ticket-dept { margin: 11px 0 4px; color: #6b7c99; font-size: .76rem }
.staff-ticket h3 { margin: 0; color: #293b5c; font-size: .98rem; font-weight: 600; line-height: 1.65; overflow-wrap: anywhere }
.staff-ticket footer { margin-top: 10px; color: #9aa7bd; font-size: .7rem; font-family: ui-monospace, Consolas, monospace; letter-spacing: .03em }
.staff-ticket footer { display: flex; align-items: center; justify-content: space-between; gap: 10px }
.ticket-preview { margin: 10px 0 0; padding: 8px 11px; border-radius: 9px; background: #f2f6fd; color: #586a87; font-size: .78rem; line-height: 1.6; overflow-wrap: anywhere }
.ticket-preview span { color: #8a98b2 }
.ticket-open { margin-left: auto; border: 0; background: transparent; color: #3b6ef5; font-family: inherit; font-size: .76rem; font-weight: 650; padding: 0 }
.ticket-open:hover:enabled { text-decoration: underline }
.ticket-modal { position: fixed; inset: 0; z-index: 60; display: grid; place-items: center; padding: 24px; background: #0f1e3cb8; backdrop-filter: blur(3px) }
.ticket-dialog { width: min(660px, 100%); max-height: 86vh; display: flex; flex-direction: column; background: #fff; border-radius: 20px; box-shadow: 0 30px 70px #0b1c3d55; overflow: hidden }
.dialog-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; padding: 22px 24px 16px; border-bottom: 1px solid #eef2f8 }
.dialog-kicker { margin: 0 0 5px; color: #3b6ef5; font-size: .7rem; font-weight: 700; letter-spacing: .08em }
.dialog-head h2 { margin: 0; color: #16233f; font: 650 1.12rem/1.55 var(--serif) }
.dialog-meta { display: flex; align-items: center; gap: 10px; margin: 9px 0 0; color: #93a0b7; font-size: .72rem }
.dialog-close { flex: none; width: 32px; height: 32px; border: 1px solid #dfe7f4; border-radius: 10px; background: #fff; color: #6b7c99; font-size: 1.1rem; line-height: 1 }
.dialog-error { margin: 12px 24px 0; padding: 9px 12px; border: 1px solid #f3c2bc; border-radius: 9px; background: #fdf3f2; color: #b42318; font-size: .8rem }
.dialog-messages { flex: 1; display: flex; flex-direction: column; gap: 10px; padding: 18px 24px; overflow: auto; background: #f8faff }
.dialog-empty { margin: 12px 0; color: #8a98b2; font-size: .82rem; text-align: center }
.dialog-message { max-width: 86%; padding: 10px 13px; border: 1px solid #e2ebf8; border-radius: 13px; background: #fff }
.dialog-message.from-agent { align-self: flex-end; background: #edf3ff; border-color: #d3e1ff }
.dialog-message header { display: flex; align-items: baseline; justify-content: space-between; gap: 12px; margin-bottom: 4px }
.dialog-message strong { color: #2c3e5c; font-size: .74rem }
.dialog-message time { color: #98a6bd; font-size: .66rem }
.dialog-message p { margin: 0; color: #253753; font-size: .86rem; line-height: 1.7; white-space: pre-wrap; overflow-wrap: anywhere }
.dialog-actions { display: flex; gap: 10px; padding: 14px 24px 0; border-top: 1px solid #eef2f8 }
.dialog-btn { border: 1px solid #d5e0f2; background: #fff; color: #3c4f76; border-radius: 9px; padding: 7px 14px; font-size: .78rem; font-weight: 600 }
.dialog-btn.primary { border-color: transparent; background: linear-gradient(135deg, #3b6ef5, #5b86f7); color: #fff }
.dialog-btn:hover:enabled { border-color: #7ea6f8; background: #f4f8ff }
.dialog-btn.primary:hover:enabled { background: linear-gradient(135deg, #3b6ef5, #5b86f7); filter: brightness(1.05) }
.dialog-composer { padding: 12px 24px 20px }
.dialog-composer label { display: block; color: #44557a; font-size: .8rem; font-weight: 650; margin-bottom: 6px }
.dialog-composer textarea { width: 100%; resize: vertical; min-height: 64px; border: 1px solid #d7e1f1; border-radius: 11px; background: #fbfcff; color: #1c2b4a; padding: 10px 12px; font-size: .85rem; line-height: 1.65 }
.dialog-composer textarea:focus { outline: none; border-color: #6b95fb; background: #fff; box-shadow: 0 0 0 3px #3b6ef521 }
.dialog-composer-foot { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-top: 8px }
.dialog-composer-foot small { color: #99a6bb; font-size: .69rem }
.dialog-send { border: 0; border-radius: 9px; padding: 8px 18px; background: linear-gradient(135deg, #3b6ef5, #5b86f7); color: #fff; font-size: .82rem; font-weight: 650 }
.dialog-send:disabled { opacity: .55 }
.staff-block { padding: 22px 24px; background: #fff; border: 1px solid #e3ebf7; border-radius: 16px; box-shadow: 0 8px 24px #2b4a7a0d }
.staff-block h2 { font: 650 1.05rem/1.4 var(--serif); margin-bottom: 10px }
.staff-note { color: #4b5b66; font-size: .9rem; line-height: 1.8 }
.staff-note code { background: #eef1ee; border-radius: 4px; padding: 1px 6px; font-size: .82rem }
@media (max-width: 760px) {
  .agent-ident { display: none }
}
@media (max-width: 640px) {
  .agent-summary { align-items: stretch; flex-direction: column; padding: 16px }
  .agent-stats { width: 100% }
  .stat-card { flex: 1 }
  .ticket-panel-head { flex-direction: column }
}
</style>
