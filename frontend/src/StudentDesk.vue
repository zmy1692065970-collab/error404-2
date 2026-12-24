<script setup>
import { computed, nextTick, onMounted, onUnmounted, ref } from 'vue'

import { api, studentProfile } from './modules/platform/module.js'
import ChatPanel from './modules/chat/ChatPanel.vue'
import { transferConsent, rateTicket, closeTicket, createTicket, departmentOptions, getTicket, listTickets, reopenTicket, sendTicketMessage, withdrawTicket } from './modules/tickets/module.js'
import StudentOverview from './StudentOverview.vue'
import StudentProfile from './StudentProfile.vue'

const props = defineProps({ student: Object })
const emit = defineEmits(['logout'])
const pages = ['服务首页', '在线问答', '问答记录', '人工咨询', '个人资料']
const navMeta = { '服务首页': '概览与快捷入口', '在线问答': '查办事指引', '问答记录': '回看历史答复', '人工咨询': '部门跟进处理', '个人资料': '姓名与学籍信息' }
const page = ref(pages[0])
const emptyProfile = () => ({ name: '', studentNo: '', gender: '', grade: '', education: '', major: '', college: '' })
const profile = ref(emptyProfile())
const summary = ref(''), department = ref('学生事务中心'), consent = ref(false), transferAllowed = ref(false)
const summaryInput = ref(null)
const chatRef = ref(null)
const chatBusy = ref(false), tickets = ref([])
const busy = ref(false), error = ref(''), notice = ref('')
const activeTicket = ref(null), activeMessages = ref([]), replyDraft = ref(''), ticketBusy = ref(false), ticketError = ref(''), ticketNotice = ref('')
const ticketFilter = ref('全部')
const progressSteps = ['已提交', '处理中', '已回复', '已关闭']
let ticketRequestId = '', ticketRequestSignature = ''

const timeFormat = new Intl.DateTimeFormat('zh-CN', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit', hour12: false })
const todayLabel = new Intl.DateTimeFormat('zh-CN', { month: 'long', day: 'numeric', weekday: 'short' }).format(new Date())
const openTicketCount = computed(() => tickets.value.filter(ticket => !isTerminal(ticket.status)).length)
const displayName = computed(() => profile.value.name?.trim() || props.student.username)
const ticketFilters = computed(() => {
  const counts = {}
  for (const ticket of tickets.value) counts[ticket.status] = (counts[ticket.status] || 0) + 1
  return [{ label: '全部', count: tickets.value.length }, ...Object.entries(counts).map(([label, count]) => ({ label, count }))]
})
const visibleTickets = computed(() => ticketFilter.value === '全部' ? tickets.value : tickets.value.filter(ticket => ticket.status === ticketFilter.value))
const activeStep = computed(() => {
  const status = activeTicket.value?.status
  if (status === '已关闭') return 3
  if (['待受理', '处理中', '已回复'].includes(status)) return ['待受理', '处理中', '已回复'].indexOf(status)
  return -1
})

async function run(action) {
  if (busy.value) return
  busy.value = true
  error.value = ''; notice.value = ''
  try {
    await action()
  } catch {
    error.value = '服务暂时无法连接，请稍后重试。'
  } finally { busy.value = false }
}
async function loadProfile() {
  try {
    profile.value = { ...emptyProfile(), ...(await studentProfile.get()) }
  } catch {
    /* 资料加载失败不阻塞服务台；个人资料页保存时会返回具体错误 */
  }
}
function applyProfile(saved) {
  profile.value = { ...emptyProfile(), ...profile.value, ...saved }
}
onMounted(loadProfile)
async function logout() {
  await run(async () => { await api('auth/logout', {}); emit('logout') })
}
function navigate(next) {
  if (busy.value) return
  page.value = next; notice.value = ''; error.value = ''
  if (next === '个人资料') loadProfile()
  if (next === '人工咨询') run(async () => {
    tickets.value = await listTickets()
    if (ticketFilter.value !== '全部' && !tickets.value.some(ticket => ticket.status === ticketFilter.value)) ticketFilter.value = '全部'
  })
}
function askFromOverview(question) {
  if (busy.value || chatBusy.value) return
  notice.value = ''; error.value = ''
  page.value = '在线问答'
  nextTick(() => chatRef.value?.askExternal(question))
}
function openTicketFromOverview(ticket) {
  if (busy.value || ticketBusy.value) return
  notice.value = ''; error.value = ''
  page.value = '人工咨询'
  nextTick(() => openTicket(ticket))
}
function syncOverviewData({ tickets: latestTickets }) {
  tickets.value = latestTickets
  if (ticketFilter.value !== '全部' && !tickets.value.some(ticket => ticket.status === ticketFilter.value)) ticketFilter.value = '全部'
}
function transfer(question) {
  summary.value = question; consent.value = false; transferAllowed.value = false
  navigate('人工咨询')
}
function newRequestId() {
  return globalThis.crypto?.randomUUID?.() || `${Date.now()}-${Math.random().toString(16).slice(2)}`
}
function submitTicket() {
  const text = summary.value.trim()
  const signature = JSON.stringify([text, department.value, transferAllowed.value])
  if (ticketRequestSignature !== signature) {
    ticketRequestSignature = signature
    ticketRequestId = newRequestId()
  }
  const requestId = ticketRequestId
  run(async () => {
    const created = await createTicket({ text, department: department.value, consent: consent.value, transferAllowed: transferAllowed.value, requestId })
    if (!tickets.value.some(ticket => ticket.id === created.id)) tickets.value.unshift(created)
    ticketFilter.value = '全部'
    summary.value = ''; consent.value = false; transferAllowed.value = false; ticketRequestId = ''; ticketRequestSignature = ''
    notice.value = '咨询已提交，可在“我的咨询单”查看受理状态。'
  })
}
function formatTime(value) {
  const date = value ? new Date(value) : null
  return date && !Number.isNaN(date.getTime()) ? timeFormat.format(date) : '刚刚'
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
function isTerminal(status) {
  return status === '已关闭' || status === '已撤销'
}
function replyPlaceholder(ticket) {
  if (ticket.status === '已关闭') return '咨询单已关闭，重新开启后可继续补充。'
  if (ticket.status === '已撤销') return '咨询单已撤销，请重新提交新的咨询单。'
  return '补充时间、地点或新的情况…'
}
function withdrawActiveTicket() {
  ticketAction(async () => {
    await withdrawTicket(activeTicket.value.id)
    await refreshTicket()
    ticketNotice.value = '已撤销咨询单，客服将不再处理。'
  })
}
function focusComposer() {
  summaryInput.value?.focus()
}

async function openTicket(ticket) {
  if (ticketBusy.value) return
  ticketBusy.value = true; ticketError.value = ''; ticketNotice.value = ''
  try {
    const detail = await getTicket(ticket.id)
    activeTicket.value = detail.ticket; activeMessages.value = detail.messages
    replyDraft.value = ''
  } catch (failure) {
    ticketError.value = failure.message || '暂时无法读取咨询单，请稍后重试。'
  } finally { ticketBusy.value = false }
}
const stars = ref(0)
function toggleConsent() {
  const allow = !activeTicket.value.transferAllowed
  if (allow && !confirm('同意将本单及全部对话转交其他承接部门一次？')) return
  ticketAction(async () => {
    await transferConsent(activeTicket.value.id, allow)
    await refreshTicket()
    ticketNotice.value = allow ? '已授权转交一次。' : '已取消转交授权。'
  })
}
function evaluateService() {
  ticketAction(async () => {
    await rateTicket(activeTicket.value.id, stars.value)
    await refreshTicket()
    ticketNotice.value = '感谢你的评价。'
  })
}
let timer, checking = false
async function checkUpdates() {
  if (document.hidden || page.value !== '人工咨询' || busy.value || ticketBusy.value || checking) return
  checking = true
  const before = activeTicket.value
  const previous = tickets.value
  try {
    const fresh = await listTickets()
    if (busy.value || ticketBusy.value || before !== activeTicket.value || tickets.value !== previous) return
    const changed = fresh.find(t => t.id === before?.id && t.updatedAt !== before.updatedAt)
    if (changed) {
      const result = await getTicket(changed.id)
      if (ticketBusy.value || before !== activeTicket.value) return
      activeTicket.value = result.ticket
      activeMessages.value = result.messages
      ticketNotice.value = '咨询进度已更新，当前承接部门为' + result.ticket.department + '。'
    }
    syncOverviewData({ tickets: fresh })
  } catch (e) {
    if (before && before === activeTicket.value) ticketError.value = e.message
  } finally { checking = false }
}
onMounted(() => { timer = setInterval(checkUpdates, 30000) })
onUnmounted(() => clearInterval(timer))
function closeDetail() {
  if (ticketBusy.value) return
  stars.value = 0
  activeTicket.value = null; activeMessages.value = []; ticketError.value = ''; ticketNotice.value = ''
}
async function refreshTicket() {
  if (!activeTicket.value) return
  const detail = await getTicket(activeTicket.value.id)
  activeTicket.value = detail.ticket; activeMessages.value = detail.messages
  const index = tickets.value.findIndex(item => item.id === detail.ticket.id)
  if (index >= 0) tickets.value.splice(index, 1, detail.ticket)
  if (ticketFilter.value !== '全部' && !tickets.value.some(ticket => ticket.status === ticketFilter.value)) ticketFilter.value = '全部'
}
async function ticketAction(action) {
  if (!activeTicket.value || ticketBusy.value) return
  ticketBusy.value = true; ticketError.value = ''; ticketNotice.value = ''
  try { await action() } catch (failure) {
    ticketError.value = failure.message || '操作未成功，请稍后重试。'
  } finally { ticketBusy.value = false }
}
function sendReply() {
  const body = replyDraft.value.trim()
  if (!body) return
  ticketAction(async () => {
    await sendTicketMessage(activeTicket.value.id, body)
    replyDraft.value = ''
    await refreshTicket()
    ticketNotice.value = '补充内容已发送。'
  })
}
function closeActiveTicket() {
  ticketAction(async () => {
    await closeTicket(activeTicket.value.id); await refreshTicket(); ticketNotice.value = '已确认解决并关闭咨询单。'
  })
}
function reopenActiveTicket() {
  ticketAction(async () => {
    stars.value = 0
    await reopenTicket(activeTicket.value.id); await refreshTicket(); ticketNotice.value = '已重新开启咨询单，等待客服再次受理。'
  })
}
</script>

<template>
  <div class="workspace student-workspace">
    <aside class="rail student-rail">
      <div class="brand"><span class="mark" aria-hidden="true"><i></i><i></i><i></i></span><span>校园事务服务台<span class="brand-sub">CAMPUS SERVICE</span></span></div>
      <p class="rail-caption">我的服务</p>
      <nav aria-label="学生服务">
        <button v-for="p in pages" :key="p" :aria-current="page === p ? 'page' : undefined" :disabled="busy || chatBusy" @click="navigate(p)">
          <span class="nav-icon" aria-hidden="true">
            <svg v-if="p === '服务首页'" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="m3.5 10.5 8.5-7 8.5 7"/><path d="M5.5 9v10.5h13V9M9.5 19.5v-6h5v6"/></svg>
            <svg v-else-if="p === '在线问答'" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M20.5 11.5a8.2 8.2 0 0 1-8.4 8.1H4l-1.8.9 1.2-3.7A8.2 8.3 0 1 1 20.5 11.5Z"/><path d="M8 11.5h.01M12 11.5h.01M16 11.5h.01"/></svg>
            <svg v-else-if="p === '问答记录'" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M4 5.5A2.5 2.5 0 0 1 6.5 3h9L20 7.5v11a2.5 2.5 0 0 1-2.5 2.5h-11A2.5 2.5 0 0 1 4 18.5v-13Z"/><path d="M15 3v5h5M8 12h8M8 16h5"/></svg>
            <svg v-else-if="p === '人工咨询'" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="5" width="18" height="14" rx="2.5"/><path d="m4 7 8 5.5L20 7"/></svg>
            <svg v-else viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="8" r="3.8"/><path d="M4.8 20.2c.8-3.7 3.6-5.8 7.2-5.8s6.4 2.1 7.2 5.8"/></svg>
          </span>
          <span class="nav-copy"><strong>{{ p }}</strong><small>{{ navMeta[p] }}</small></span>
          <span v-if="p === '人工咨询' && openTicketCount" class="nav-count" :aria-label="`${openTicketCount} 条进行中`">{{ openTicketCount }}</span>
        </button>
      </nav>
      <div class="rail-tip">
        <span class="tip-orbit" aria-hidden="true">✦</span>
        <strong>不知道从哪问起？</strong>
        <p>先用智能问答查办事资料，找不到依据再交给人工客服。</p>
        <button type="button" :disabled="busy || chatBusy" @click="navigate('在线问答')">去问一句<span aria-hidden="true">→</span></button>
      </div>
      <div class="account">
        <span class="avatar" aria-hidden="true">{{ displayName[0].toUpperCase() }}</span>
        <div class="account-copy"><small>{{ profile.name?.trim() ? `学生账号 · ${student.username}` : '学生账号' }}</small><strong>{{ displayName }}</strong></div>
        <button class="logout-btn" :disabled="busy || chatBusy" aria-label="退出登录" @click="logout">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M10 4H6a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h4M9 12h11M16 8l4 4-4 4"/></svg><span>退出</span>
        </button>
      </div>
    </aside>
    <main class="desk student-main">
      <header class="student-topbar">
        <div class="student-crumb"><span>学生服务</span><i>/</i><strong>{{ page }}</strong></div>
        <div class="topbar-right"><span class="online-indicator"><i></i>服务在线</span><span class="topbar-date">{{ todayLabel }}</span></div>
      </header>
      <p v-if="error && page !== pages[0]" role="alert" class="alert">{{ error }} <button @click="navigate(page)">重新加载</button></p>
      <StudentOverview v-if="page === pages[0]" :student="student" :profile="profile" @ask="askFromOverview" @navigate="navigate" @open-ticket="openTicketFromOverview" @data="syncOverviewData" />
      <div v-show="page === pages[1] || page === pages[2]"><ChatPanel ref="chatRef" :page="page" @transfer="transfer" @navigate="navigate" @busy="chatBusy = $event" /></div>
      <StudentProfile v-if="page === pages[4]" :profile="profile" :username="student.username" @saved="applyProfile" />
    <template v-if="page === pages[3]">
      <div class="consult-page">
        <section class="consult-banner">
          <div class="consult-hero-copy">
            <p class="consult-kicker">人工咨询</p>
            <h1>把问题交给<em>对的人</em></h1>
            <p>选好承接部门，把没解决的问题留在这里。提交后，受理进度会同步显示在<span>“我的咨询单”</span>。</p>
          </div>
          <ol class="consult-journey" aria-label="咨询流程">
            <li><b>01</b><span><strong>选择部门</strong><small>找到负责这件事的部门</small></span></li>
            <li><b>02</b><span><strong>描述问题</strong><small>只共享你确认的内容</small></span></li>
            <li><b>03</b><span><strong>查看进度</strong><small>随时回来查看受理状态</small></span></li>
          </ol>
        </section>

        <div class="consult-layout">
          <form class="consult-form" @submit.prevent="submitTicket">
            <header class="form-head">
              <div>
                <p class="form-kicker">填写咨询单</p>
                <h2>告诉我们，你遇到了什么问题</h2>
                <p class="form-sub">信息写得越具体，客服越容易理解并跟进。</p>
              </div>
              <span class="form-mark" aria-hidden="true">
                <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="5" width="18" height="14" rx="2.5"/><path d="m4 7 8 5.5L20 7"/></svg>
              </span>
            </header>

            <fieldset class="dept-fieldset">
              <legend>承接部门<span>由对应部门的客服受理</span></legend>
              <div class="dept-grid">
                <label v-for="item in departmentOptions" :key="item.name" class="dept-option" :class="['tone-' + item.tone, { selected: department === item.name }]">
                  <input type="radio" name="department" :value="item.name" v-model="department" :disabled="busy">
                  <span class="dept-icon" aria-hidden="true">{{ item.mark }}</span>
                  <span class="dept-copy"><strong>{{ item.name }}</strong><small>{{ item.desc }}</small></span>
                  <span class="dept-check" aria-hidden="true"></span>
                </label>
              </div>
            </fieldset>

            <div class="summary-field">
              <div class="field-head"><label for="summary">问题描述</label><span>{{ summary.length }} / 500</span></div>
              <p>可以说明事情经过、发生地点，或你希望得到的帮助。</p>
              <textarea id="summary" ref="summaryInput" v-model="summary" :disabled="busy" maxlength="500" required placeholder="例如：我的校园卡在图书馆丢了，想了解挂失和补办需要准备什么。"></textarea>
            </div>

            <label class="consult-check">
              <input v-model="consent" type="checkbox" :disabled="busy" required>
              <span>同意将上述问题描述共享给所选的承接部门</span>
            </label>

            <label class="consult-check">
              <input v-model="transferAllowed" type="checkbox" :disabled="busy">
              <span>可选：允许客服将本单及对话转交其他承接部门一次</span>
            </label>
            <div class="form-actions">
              <p>
                <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="5" y="10" width="14" height="10" rx="2"/><path d="M8 10V7a4 4 0 0 1 8 0v3"/></svg>
                <span>咨询单仅你与授权部门客服可见</span>
              </p>
              <button type="submit" class="consult-submit" :disabled="busy || !consent || !summary.trim()">
                <span>{{ busy ? '正在提交…' : '提交咨询' }}</span>
                <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M5 12h14M13 6l6 6-6 6"/></svg>
              </button>
            </div>
            <p v-if="notice" role="status" class="consult-notice"><span class="notice-check" aria-hidden="true">✓</span>{{ notice }}</p>
          </form>

          <aside class="consult-side" aria-labelledby="my-tickets-title">
            <header class="side-head">
              <div>
                <p>咨询记录</p>
                <h2 id="my-tickets-title">我的咨询单</h2>
              </div>
              <span class="side-count" :aria-label="`共 ${tickets.length} 条咨询单`"><b>{{ tickets.length }}</b><small>条</small></span>
            </header>
            <div v-if="tickets.length" class="ticket-filters" role="group" aria-label="按状态筛选咨询单">
              <button v-for="item in ticketFilters" :key="item.label" type="button" :aria-pressed="ticketFilter === item.label" :class="{ active: ticketFilter === item.label }" @click="ticketFilter = item.label">{{ item.label }}<b>{{ item.count }}</b></button>
            </div>

            <p v-if="busy && !tickets.length" class="side-state">正在读取咨询单…</p>
            <div v-else-if="!tickets.length && !error" class="side-empty">
              <span class="empty-mark" aria-hidden="true">
                <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="5" width="18" height="14" rx="2.5"/><path d="m4 7 8 5.5L20 7"/></svg>
              </span>
              <strong>还没有提交咨询单</strong>
              <p>遇到在线问答解决不了的问题时，交给对应部门继续跟进。</p>
              <button type="button" class="side-link" :disabled="busy" @click="focusComposer">写第一条咨询 →</button>
            </div>
            <p v-else-if="error && !tickets.length" class="side-state">暂时没有读取到咨询单。</p>
            <p v-else-if="tickets.length && !visibleTickets.length" class="side-state">该状态下暂无咨询单。</p>

            <div v-if="tickets.length" class="ticket-list">
              <article v-for="t in visibleTickets" :key="t.id" class="consult-ticket">
                <div class="ticket-meta">
                  <span class="ticket-status" :class="statusTone(t.status)"><i aria-hidden="true"></i>{{ t.status }}</span>
                  <time :datetime="t.createdAt">{{ formatTime(t.createdAt) }}</time>
                </div>
                <p class="ticket-dept">{{ t.department }}</p>
                <h3>{{ t.text }}</h3>
                <p v-if="t.lastMessage" class="ticket-latest"><span>{{ t.lastKind === 'SYSTEM' ? '部门转交' : t.lastMessageBy === student.username ? '我的补充' : `${t.lastMessageBy || '客服'} 回复` }}</span>{{ t.lastMessage }}</p>
                <footer><span>咨询单编号</span><code>{{ shortId(t.id) }}</code><button type="button" class="ticket-open" :disabled="busy || ticketBusy" @click="openTicket(t)">查看进展与回复 →</button></footer>
              </article>
            </div>

            <div v-if="tickets.length" class="side-tip">
              <span class="tip-mark" aria-hidden="true">i</span>
              <div><strong>补充信息小建议</strong><p>写清时间、地点和已经尝试过的方法，客服能更快理解你的问题。</p></div>
            </div>

            <div class="side-foot">
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="5" y="10" width="14" height="10" rx="2"/><path d="M8 10V7a4 4 0 0 1 8 0v3"/></svg>
              <span>提交后，客服仅会在授权部门范围内查看并处理你的咨询。</span>
            </div>
          </aside>
        </div>
      </div>

      <div v-if="activeTicket" class="ticket-modal" role="dialog" aria-modal="true" aria-labelledby="ticket-dialog-title" @click.self="closeDetail">
        <section class="ticket-dialog">
          <header class="dialog-head">
            <div>
              <p class="dialog-kicker">{{ activeTicket.department }} · 咨询单 {{ shortId(activeTicket.id) }}</p>
              <h2 id="ticket-dialog-title">{{ activeTicket.text }}</h2>
              <p class="dialog-meta"><span class="ticket-status" :class="statusTone(activeTicket.status)"><i aria-hidden="true"></i>{{ activeTicket.status }}</span><span>{{ formatTime(activeTicket.createdAt) }}</span></p>
            </div>
            <button type="button" class="dialog-close" aria-label="关闭" :disabled="ticketBusy" @click="closeDetail">×</button>
          </header>
          <div v-if="activeTicket.status !== '已撤销'" class="ticket-progress" aria-label="咨询单处理进度">
            <template v-for="(step, index) in progressSteps" :key="step">
              <div class="progress-step" :class="{ reached: index <= activeStep, current: index === activeStep }">
                <span class="progress-node" aria-hidden="true">{{ index < activeStep ? '✓' : index + 1 }}</span><small>{{ step }}</small>
              </div>
              <span v-if="index < progressSteps.length - 1" class="progress-line" :class="{ reached: index < activeStep }" aria-hidden="true"></span>
            </template>
          </div>
          <p v-else class="progress-withdrawn">该咨询单已撤销，不再进入处理流程。</p>
          <p v-if="ticketError" role="alert" class="dialog-error">{{ ticketError }}</p>
          <p v-if="ticketNotice" role="status" class="dialog-notice">{{ ticketNotice }}</p>
          <div class="dialog-messages" aria-live="polite">
            <p v-if="!activeMessages.length" class="dialog-empty">客服还没有回复。你可以继续补充信息，回复会显示在这里。</p>
            <article v-for="m in activeMessages" :key="m.id" class="dialog-message" :class="m.authorKind !== 'STUDENT' ? 'from-agent' : 'from-student'">
              <header><strong>{{ m.authorKind === 'SYSTEM' ? '部门转交' : m.authorKind === 'AGENT' ? `${m.authorName || '客服'} · 客服` : '我' }}</strong><time :datetime="m.createdAt">{{ formatTime(m.createdAt) }}</time></header>
              <p>{{ m.body }}</p>
            </article>
          </div>
          <div class="dialog-actions">
            <span v-if="activeTicket.status === '待受理'" class="dialog-guidance">已提交，等待授权部门客服受理。</span>
            <span v-else-if="activeTicket.status === '处理中'" class="dialog-guidance">客服正在处理，收到答复后你可以确认是否解决。</span>
            <span v-else-if="activeTicket.status === '已回复'" class="dialog-guidance">请查看客服答复，确认是否已经解决。</span>
            <span v-else-if="activeTicket.status === '已撤销'" class="dialog-guidance">咨询单已撤销，如仍需帮助请重新提交。</span>
            <button v-if="activeTicket.status === '已回复'" type="button" class="dialog-btn primary" :disabled="ticketBusy" @click="closeActiveTicket">确认已解决</button>
            <button v-else-if="activeTicket.status === '已关闭'" type="button" class="dialog-btn" :disabled="ticketBusy" @click="reopenActiveTicket">重新开启</button>
            <button v-if="!isTerminal(activeTicket.status)" type="button" class="dialog-btn" :disabled="ticketBusy" @click="toggleConsent">{{ activeTicket.transferAllowed ? '取消转交授权' : '允许转交一次' }}</button>
            <button v-if="!isTerminal(activeTicket.status)" type="button" class="dialog-btn danger" :disabled="ticketBusy" @click="withdrawActiveTicket">撤销咨询</button>
          </div>
          <div v-if="activeTicket.status === '已关闭'" class="dialog-composer">
            <strong v-if="activeTicket.rating">我的服务评价 · {{ activeTicket.rating }} 星</strong>
            <form v-else @submit.prevent="evaluateService">
              <strong>这次服务让你满意吗？</strong>
              <div class="dialog-composer-foot">
                <div><button v-for="i in 5" :key="i" type="button" class="rating-star" :aria-label="i+'星'" :aria-pressed="stars===i" :disabled="ticketBusy" @click="stars=i">{{ i <= stars ? '★' : '☆' }}</button></div>
                <small>{{ ['','非常不满意','不满意','一般','满意','非常满意'][stars] }}</small>
                <button class="dialog-send" :disabled="!stars || ticketBusy">提交评价</button>
              </div>
            </form>
          </div>
          <form v-else-if="!isTerminal(activeTicket.status)" class="dialog-composer" @submit.prevent="sendReply">
            <label for="ticket-reply">补充说明</label>
            <textarea id="ticket-reply" v-model="replyDraft" :disabled="ticketBusy || isTerminal(activeTicket.status)" maxlength="1000" rows="2" :placeholder="replyPlaceholder(activeTicket)"></textarea>
            <div class="dialog-composer-foot">
              <small>{{ replyDraft.length }} / 1000</small>
              <button type="submit" class="dialog-send" :disabled="ticketBusy || !replyDraft.trim() || isTerminal(activeTicket.status)">{{ ticketBusy ? '发送中…' : '发送' }}</button>
            </div>
          </form>
        </section>
      </div>
    </template>
  </main></div>
</template>

<style scoped>
.rating-star{font-size:1.45rem;border:0;background:transparent;color:#c67a08;padding:2px}
.dialog-composer-foot{flex-wrap:wrap}
.workspace.student-workspace { --serif: 'Noto Serif CJK SC', 'Songti SC', 'STSong', 'SimSun', serif; display: grid; grid-template-columns: 254px minmax(0, 1fr); min-height: 100svh; color: #172947; background: radial-gradient(circle at 96% 2%, #e2edff80 0%, transparent 31%), radial-gradient(circle at 15% 96%, #eee8ff5c 0%, transparent 30%), #f4f7fd; }
.student-workspace .student-rail { position: sticky; top: 0; z-index: 20; align-self: start; display: flex; flex-direction: column; width: 100%; height: 100svh; padding: 31px 19px 19px; overflow: hidden; color: #243a5e; background: radial-gradient(circle at 8% 4%, #dcebff 0%, transparent 32%), radial-gradient(circle at 93% 84%, #e9e7ff80 0%, transparent 30%), linear-gradient(180deg, #ffffff 0%, #f9fbff 58%, #eef4ff 100%); border: 0; border-right: 1px solid #e0e9f6; box-shadow: 8px 0 28px #27477e0d; }
.student-rail::before { content: ''; position: absolute; top: -78px; right: -105px; width: 245px; height: 245px; border: 1px solid #8db1ef30; border-radius: 50%; box-shadow: 0 0 0 27px #8db1ef12, 0 0 0 54px #8db1ef09; pointer-events: none; }
.student-rail .brand { position: relative; z-index: 1; display: flex; align-items: center; gap: 10px; flex: none; padding: 0 6px; border: 0; color: #17335d; font: 650 1.05rem/1.35 var(--serif); letter-spacing: .02em; white-space: nowrap; }
.student-rail .brand .mark { flex: none; width: 27px; height: 27px; color: #3b6ef5; filter: drop-shadow(0 4px 7px #2c5dcc2b); }
.student-rail .brand .mark i { width: 5px; background: linear-gradient(180deg, #7eabff, #3c6ff2); }
.brand-sub { display: block; margin-top: 3px; color: #7890b6; font: 600 .49rem/1.2 'Segoe UI', sans-serif; letter-spacing: .18em; }
.rail-caption { position: relative; margin: 39px 12px 11px; color: #7d92b2; font-size: .62rem; font-weight: 600; letter-spacing: .17em; }
.student-workspace .student-rail nav { position: relative; z-index: 1; display: flex; flex-direction: column; gap: 7px; margin: 0; }
.student-workspace .student-rail nav button { display: flex; align-items: center; gap: 11px; width: 100%; padding: 11px 12px; border: 1px solid transparent; border-radius: 14px; background: transparent; color: #536985; text-align: left; transition: background .17s ease, color .17s ease, box-shadow .17s ease, transform .17s ease; }
.student-workspace .student-rail nav button:hover:enabled { background: #edf4ff; color: #2855c4; }
.student-workspace .student-rail nav button[aria-current="page"] { color: #fff; border-color: #ffffff40; background: linear-gradient(115deg, #4b84fb 0%, #3869ee 55%, #315ce0 100%); box-shadow: 0 10px 22px #3a66d533, inset 0 1px 0 #ffffff40; }
.student-workspace .student-rail nav button[aria-current="page"]:hover:enabled { color: #fff; background: linear-gradient(115deg, #4b84fb 0%, #3869ee 55%, #315ce0 100%); }
.student-workspace .student-rail .nav-icon { display: grid; place-items: center; flex: none; width: 34px; height: 34px; border-radius: 10px; background: #edf3ff; color: #5d7fbe; font: inherit; transition: background .17s, color .17s; }
.student-workspace .student-rail .nav-icon svg { width: 19px; height: 19px; }
.student-workspace .student-rail nav button:hover:enabled .nav-icon { color: #2a57d4; background: #e2edff; }
.student-workspace .student-rail nav button[aria-current="page"] .nav-icon { color: #fff; background: #ffffff24; }
.student-workspace .student-rail nav button[aria-current="page"]:hover:enabled .nav-icon { color: #fff; background: #ffffff24; }
.nav-copy { display: flex; flex-direction: column; gap: 2px; flex: 1; min-width: 0; }
.nav-copy strong { color: inherit; font-size: .84rem; font-weight: 600; line-height: 1.35; }
.nav-copy small { overflow: hidden; color: #8b9bb5; font-size: .59rem; font-weight: 400; line-height: 1.4; text-overflow: ellipsis; white-space: nowrap; }
.student-workspace .student-rail nav button[aria-current="page"] .nav-copy small { color: #e3edff; }
.nav-count { display: grid; place-items: center; flex: none; min-width: 21px; height: 21px; padding: 0 6px; border-radius: 999px; background: #ffd48a; color: #2b3e60; font-size: .62rem; font-weight: 700; line-height: 1; box-shadow: 0 3px 8px #b8792029; }
.rail-tip { position: relative; overflow: hidden; flex: none; margin-top: auto; margin-bottom: 17px; padding: 16px 15px 15px; border: 1px solid #dce8fb; border-radius: 17px; background: linear-gradient(145deg, #f1f7ff, #e9f1ff); box-shadow: inset 0 1px 0 #fff; }
.rail-tip::after { content: ''; position: absolute; right: -32px; bottom: -42px; width: 112px; height: 112px; border: 1px solid #8fb2ed38; border-radius: 50%; pointer-events: none; }
.tip-orbit { display: grid; place-items: center; width: 28px; height: 28px; margin-bottom: 10px; border: 1px solid #c9daf3; border-radius: 9px; background: #fff; color: #d29026; font-size: 15px; box-shadow: 0 4px 10px #355baa14; }
.rail-tip>strong { display: block; color: #233b60; font-size: .79rem; font-weight: 600; }
.rail-tip p { margin: 5px 0 11px; color: #687e9f; font-size: .68rem; line-height: 1.72; }
.rail-tip button { position: relative; z-index: 1; display: inline-flex; align-items: center; gap: 7px; padding: 0; border: 0; background: transparent; color: #315fd5; font-size: .71rem; font-weight: 600; }
.rail-tip button span { font-size: .9rem; transition: transform .16s ease; }
.rail-tip button:hover:enabled span { transform: translateX(3px); }
.student-workspace .student-rail .account { display: flex; align-items: center; flex: none; gap: 9px; margin: 0; padding: 15px 2px 0; border: 0; border-top: 1px solid #dfe8f5; border-radius: 0; background: transparent; }
.student-workspace .student-rail .account .avatar { display: grid; place-items: center; flex: none; width: 35px; height: 35px; border-radius: 12px; background: linear-gradient(135deg, #ffdd9d, #ffad63); color: #263c61; font: 700 .98rem/1 var(--serif); box-shadow: 0 6px 14px #07173540; }
.account-copy { display: flex; flex-direction: column; gap: 1px; flex: 1; min-width: 0; }
.student-workspace .student-rail .account-copy small { display: block; color: #889ab7; font-size: .57rem; line-height: 1.5; letter-spacing: .05em; }
.student-workspace .student-rail .account-copy strong { display: block; overflow: hidden; color: #223a60; font-size: .77rem; font-weight: 600; line-height: 1.45; text-overflow: ellipsis; white-space: nowrap; }
.student-workspace .student-rail .account .logout-btn { display: inline-flex; align-items: center; gap: 4px; flex: none; margin: 0; padding: 6px 3px; border: 0; border-radius: 7px; background: transparent; color: #57739d; font-size: .66rem; font-weight: 500; }
.student-workspace .student-rail .account .logout-btn:hover:enabled { color: #2455c9; background: #edf4ff; }
.student-workspace .student-rail .account .logout-btn svg { width: 14px; height: 14px; }

.student-workspace .student-main { width: 100%; max-width: 1600px; min-width: 0; margin: 0 auto; padding: 0 clamp(24px, 3.5vw, 56px) 62px; background: transparent; }
.student-topbar { display: flex; align-items: center; justify-content: space-between; gap: 14px; min-height: 67px; border-bottom: 1px solid #dfe8f5; }
.student-crumb { display: flex; align-items: center; gap: 9px; color: #8d9db8; font-size: .74rem; }
.student-crumb i { color: #bcc9dc; font-style: normal; }
.student-crumb strong { color: #334969; font-weight: 600; }
.topbar-right { display: flex; align-items: center; gap: 12px; color: #7d90ad; font-size: .67rem; }
.online-indicator { display: inline-flex; align-items: center; gap: 6px; padding: 4px 10px; border: 1px solid #d3eee3; border-radius: 999px; background: #f2fbf7; color: #267a5e; font-weight: 600; white-space: nowrap; }
.online-indicator i { width: 5px; height: 5px; border-radius: 50%; background: #31b384; box-shadow: 0 0 0 3px #31b3841b; }
.topbar-date { padding-left: 12px; border-left: 1px solid #dce6f3; white-space: nowrap; }
.student-workspace .student-main .alert { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin-top: 14px; padding: 10px 14px; border: 1px solid #f3c2bc; border-radius: 11px; background: #fff5f4; font-size: .8rem; }
.student-workspace .student-main .alert button { padding: 3px 8px; border: 0; border-radius: 6px; background: #fbe0dd; color: #9f2c22; font-size: .74rem; font-weight: 600; }

.consult-page { padding-top: clamp(18px, 2vw, 24px) }
.consult-banner { position: relative; isolation: isolate; overflow: hidden; display: flex; align-items: center; justify-content: space-between; gap: 40px; min-height: 196px; padding: clamp(26px, 2.7vw, 36px) clamp(26px, 3.3vw, 44px); border: 1px solid #d9e6fa; border-radius: 24px; color: #1a2d4d; background: radial-gradient(circle at 88% 8%, #c6dcff80 0%, transparent 36%), radial-gradient(circle at 10% 110%, #ddd5ff66 0%, transparent 32%), linear-gradient(120deg, #eff6ff 0%, #f9fbff 50%, #edf4ff 100%); box-shadow: 0 19px 42px #2d55a31c; }
.consult-banner::before { content: ''; position: absolute; z-index: 0; right: -74px; top: -138px; width: 360px; height: 360px; border: 1px solid #7ea6f526; border-radius: 50%; box-shadow: 0 0 0 36px #7ea6f510, 0 0 0 72px #7ea6f508; pointer-events: none; }
.consult-banner::after { content: ''; position: absolute; z-index: 0; left: 37%; bottom: -150px; width: 300px; height: 300px; border-radius: 50%; background: radial-gradient(circle, #b4c9ff40 0%, transparent 66%); pointer-events: none; }
.consult-hero-copy, .consult-journey { position: relative; z-index: 1; min-width: 0; }
.consult-kicker { display: inline-flex; align-items: center; gap: 9px; margin: 0 0 7px; color: #3e6de3; font-size: .72rem; font-weight: 700; letter-spacing: .18em; }
.consult-kicker::before { content: ''; width: 16px; height: 1px; background: currentColor; opacity: .8; }
.consult-banner h1 { margin: 0; color: #142847; font: 700 clamp(2.05rem, 2.9vw, 2.8rem)/1.27 var(--serif); letter-spacing: .015em; text-wrap: balance; }
.consult-banner h1 em { color: #c57d1c; font-style: normal; }
.consult-hero-copy>p:last-child { max-width: 43em; margin: 10px 0 0; color: #5b7092; font-size: .88rem; line-height: 1.75; }
.consult-hero-copy>p:last-child span { white-space: nowrap; }
.consult-journey { display: grid; flex: none; gap: 9px; width: 248px; margin: 0; padding: 14px 16px; list-style: none; border: 1px solid #d5e3f7; border-radius: 16px; background: #ffffffc9; box-shadow: 0 12px 26px #3259a817; backdrop-filter: blur(8px); }
.consult-journey li { display: flex; align-items: center; gap: 10px; }
.consult-journey b { display: grid; place-items: center; flex: none; width: 27px; height: 27px; border-radius: 8px; background: #e9f1ff; color: #355fbf; font: 650 .65rem/1 ui-monospace, Consolas, monospace; }
.consult-journey span { display: flex; flex-direction: column; gap: 1px; min-width: 0; }
.consult-journey strong { color: #263d60; font-size: .8rem; font-weight: 600; line-height: 1.35; }
.consult-journey small { overflow: hidden; color: #7387a5; font-size: .68rem; line-height: 1.4; text-overflow: ellipsis; white-space: nowrap; }

.consult-layout { display: grid; grid-template-columns: minmax(0, 1.42fr) minmax(300px, .68fr); gap: 24px; align-items: stretch; margin-top: 22px; }
.consult-form, .consult-side { position: relative; min-width: 0; border: 1px solid #e2eaf6; border-radius: 22px; box-shadow: 0 16px 44px #2a437014; }
.consult-form { padding: clamp(24px, 2.4vw, 32px); background: #fff; }
.form-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 20px; margin-bottom: 20px; padding-bottom: 18px; border-bottom: 1px solid #eef2f8; }
.form-kicker { margin: 0 0 4px; color: #3b6ef5; font-size: .7rem; font-weight: 700; letter-spacing: .14em; }
.form-head h2 { margin: 0; color: #16233f; font: 650 clamp(1.2rem, 1.55vw, 1.45rem)/1.4 var(--serif); }
.form-sub { margin: 7px 0 0; color: #8a98b2; font-size: .78rem; line-height: 1.6; }
.form-mark { display: grid; place-items: center; flex: none; width: 44px; height: 44px; border-radius: 14px; color: #3b6ef5; background: linear-gradient(135deg, #e8f0ff, #f1edff); box-shadow: inset 0 0 0 1px #3b6ef514; }
.form-mark svg { width: 21px; height: 21px; }

.dept-fieldset { min-width: 0; margin: 0; padding: 0; border: 0; }
.dept-fieldset legend { display: flex; align-items: baseline; flex-wrap: wrap; gap: 8px; width: 100%; margin: 0 0 10px; padding: 0; color: #2c3e5c; font-size: .88rem; font-weight: 650; }
.dept-fieldset legend span { color: #93a0b7; font-size: .72rem; font-weight: 400; }
.dept-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px; }
.dept-option { position: relative; display: flex; flex-direction: column; align-items: flex-start; gap: 8px; min-width: 0; padding: 12px 13px 11px; border: 1px solid #e0e8f5; border-radius: 14px; background: #fbfcff; cursor: pointer; transition: border-color .16s ease, box-shadow .16s ease, background .16s ease, transform .16s ease; }
.dept-option:hover { border-color: #b9cdf4; background: #fff; transform: translateY(-1px); }
.dept-option input { position: absolute; width: 1px; height: 1px; opacity: 0; pointer-events: none; }
.dept-option:focus-within { outline: 3px solid #7ea6f8; outline-offset: 2px; }
.dept-option:has(input:disabled) { cursor: default; opacity: .72; }
.dept-icon { display: grid; place-items: center; width: 30px; height: 30px; border-radius: 9px; font: 650 .8rem/1 var(--serif); transition: background .16s ease, color .16s ease; }
.dept-copy { display: flex; flex-direction: column; align-items: flex-start; gap: 2px; min-width: 0; max-width: 100%; }
.dept-copy strong { color: #263958; font-size: .82rem; font-weight: 650; line-height: 1.35; white-space: nowrap; }
.dept-copy small { overflow: hidden; max-width: 100%; color: #8f9db5; font-size: .66rem; line-height: 1.4; text-overflow: ellipsis; white-space: nowrap; }
.dept-check { position: absolute; top: 12px; right: 12px; width: 16px; height: 16px; border: 1.5px solid #cbd8eb; border-radius: 50%; background: #fff; transition: border-color .16s ease, background .16s ease; }
.dept-check::after { content: ''; position: absolute; left: 4px; top: 1px; width: 4px; height: 7px; border-right: 1.7px solid #fff; border-bottom: 1.7px solid #fff; transform: rotate(45deg) scale(0); transition: transform .12s ease; }
.dept-option.selected { border-color: #3b6ef5; background: #f3f7ff; box-shadow: 0 10px 22px #3b6ef51c; }
.dept-option.selected .dept-check { border-color: #3b6ef5; background: #3b6ef5; }
.dept-option.selected .dept-check::after { transform: rotate(45deg) scale(1); }
.dept-option.selected .dept-icon { color: #fff !important; background: linear-gradient(135deg, #3b6ef5, #6b95fb) !important; }
.tone-amber .dept-icon { color: #ad6500; background: #fff2d9; }
.tone-violet .dept-icon { color: #6748d8; background: #eee9ff; }
.tone-green .dept-icon { color: #19855a; background: #e6f7ee; }
.tone-blue .dept-icon { color: #2f62d4; background: #e7efff; }

.summary-field { margin-top: 18px; }
.field-head { display: flex; align-items: baseline; justify-content: space-between; gap: 12px; }
.field-head label { color: #2c3e5c; font-size: .88rem; font-weight: 650; }
.field-head span { color: #99a6bb; font-size: .69rem; font-variant-numeric: tabular-nums; }
.summary-field>p { margin: 3px 0 9px; color: #93a0b7; font-size: .72rem; }
.consult-form textarea { width: 100%; min-height: 118px; resize: vertical; border: 1px solid #d7e1f1; border-radius: 14px; background: #fbfcff; color: #1c2b4a; padding: 13px 15px; font-size: .9rem; line-height: 1.75; transition: border-color .15s, box-shadow .15s, background .15s; }
.consult-form textarea::placeholder { color: #a7b2c6; }
.consult-form textarea:hover { border-color: #bccdeb; }
.consult-form textarea:focus { outline: none; border-color: #6b95fb; background: #fff; box-shadow: 0 0 0 3px #3b6ef521; }
.consult-check { display: flex; align-items: center; gap: 9px; margin-top: 13px; padding: 10px 12px; border: 1px solid #edf2fa; border-radius: 11px; background: #f8faff; color: #586a87; font-size: .78rem; line-height: 1.55; cursor: pointer; }
.consult-check input { flex: none; width: 16px; height: 16px; margin: 0; accent-color: #3b6ef5; }
.form-actions { display: flex; align-items: center; justify-content: space-between; gap: 18px; margin-top: 16px; }
.form-actions p { display: flex; align-items: center; gap: 6px; margin: 0; color: #8c9ab1; font-size: .71rem; }
.form-actions p svg { flex: none; width: 14px; height: 14px; color: #8ca3c8; }
.consult-submit { display: inline-flex; align-items: center; justify-content: center; flex: none; gap: 9px; padding: 11px 22px; border: 0; border-radius: 11px; color: #fff; background: linear-gradient(135deg, #3b6ef5, #5b86f7); font-size: .88rem; font-weight: 650; box-shadow: 0 10px 22px #3b6ef547; transition: transform .15s, box-shadow .15s, filter .15s; }
.consult-submit:hover:enabled { filter: brightness(1.04); transform: translateY(-1px); box-shadow: 0 12px 26px #3b6ef557; }
.consult-submit:disabled { background: #cbd8f4; color: #fff; box-shadow: none; opacity: .95; }
.consult-submit svg { width: 16px; height: 16px; }
.consult-notice { display: flex; align-items: center; gap: 8px; margin: 14px 0 0; padding: 10px 12px; border: 1px solid #c5e8d5; border-radius: 10px; background: #f0fbf5; color: #1c6b4b; font-size: .8rem; }
.notice-check { display: grid; place-items: center; flex: none; width: 18px; height: 18px; border-radius: 50%; background: #2f9e6a; color: #fff; font-size: .7rem; font-weight: 700; }

.consult-side { display: flex; flex-direction: column; overflow: hidden; padding: clamp(20px, 2vw, 26px); background: linear-gradient(180deg, #fff 0%, #fbfcff 100%); }
.consult-side::before { content: ''; position: absolute; top: 0; right: 0; left: 0; height: 4px; background: linear-gradient(90deg, #3b6ef5, #7b5cf0 56%, #f6b967); opacity: .85; }
.side-head { display: flex; align-items: center; justify-content: space-between; gap: 14px; padding-bottom: 15px; border-bottom: 1px solid #eaf0f8; }
.side-head p { margin: 0 0 3px; color: #8a98b2; font-size: .68rem; font-weight: 650; letter-spacing: .12em; }
.side-head h2 { margin: 0; color: #16233f; font: 650 1.16rem/1.4 var(--serif); }
.side-count { display: inline-flex; align-items: baseline; justify-content: center; flex: none; gap: 2px; min-width: 46px; padding: 6px 10px; border: 1px solid #dae6ff; border-radius: 12px; background: #eff4ff; color: #3b6ef5; }
.side-count b { font: 650 .95rem/1 var(--serif); }
.side-count small { color: #708bc7; font-size: .66rem; }
.side-state { margin: 20px 0 6px; color: #8a98b2; font-size: .82rem; }
.side-empty { display: flex; flex: 1; flex-direction: column; align-items: center; justify-content: center; gap: 5px; min-height: 255px; padding: 34px 14px 25px; text-align: center; }
.empty-mark { display: grid; place-items: center; width: 58px; height: 58px; margin-bottom: 8px; border: 1px solid #dfe9fb; border-radius: 19px; color: #5f87dd; background: linear-gradient(145deg, #edf3ff, #f4efff); box-shadow: 0 10px 24px #3f67bf1f; }
.empty-mark svg { width: 25px; height: 25px; }
.side-empty strong { color: #2e405f; font-size: .91rem; font-weight: 650; }
.side-empty p { max-width: 25em; margin: 0; color: #8b99b0; font-size: .77rem; line-height: 1.7; }
.side-link { margin-top: 6px; padding: 5px 4px; border: 0; background: transparent; color: #3b6ef5; font-size: .8rem; font-weight: 650; }
.side-link:hover { text-decoration: underline; }
.ticket-list { display: grid; gap: 10px; max-height: 430px; margin-top: 14px; padding-right: 2px; overflow: auto; }
.consult-ticket { position: relative; overflow: hidden; padding: 15px 16px 14px; border: 1px solid #e2ebf8; border-radius: 15px; background: #fff; box-shadow: 0 4px 14px #2a43700a; }
.consult-ticket::before { content: ''; position: absolute; left: 0; top: 14px; bottom: 14px; width: 3px; border-radius: 0 3px 3px 0; background: linear-gradient(180deg, #3b6ef5, #7b5cf0); opacity: .7; }
.ticket-meta { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
.ticket-status { display: inline-flex; align-items: center; gap: 6px; padding: 3px 9px; border-radius: 999px; font-size: .68rem; font-weight: 650; line-height: 1.4; }
.ticket-status i { width: 5px; height: 5px; border-radius: 50%; background: currentColor; }
.ticket-status.waiting { color: #9a5b05; background: #fff5e4; border: 1px solid #f3dbad; }
.ticket-status.active { color: #2f62d4; background: #edf3ff; border: 1px solid #d4e2ff; }
.ticket-status.done { color: #217a50; background: #ecf9f1; border: 1px solid #c7ebd6; }
.ticket-status.withdrawn { color: #667085; background: #f2f4f7; border: 1px solid #dfe3e8; }
.ticket-meta time { color: #98a6bd; font-size: .68rem; }
.ticket-dept { margin: 10px 0 3px; color: #6b7c99; font-size: .72rem; }
.consult-ticket h3 { margin: 0; color: #253753; font-size: .88rem; font-weight: 600; line-height: 1.65; overflow-wrap: anywhere; }
.consult-ticket footer { display: flex; align-items: center; gap: 6px; margin-top: 10px; color: #9ba8bd; font-size: .66rem; }
.consult-ticket code { padding: 2px 5px; border-radius: 4px; background: #f3f6fb; color: #7c8ca6; font: 500 .66rem/1.4 ui-monospace, Consolas, monospace; letter-spacing: .04em; }
.side-tip { display: flex; align-items: flex-start; gap: 9px; margin-top: 14px; padding: 12px 13px; border: 1px dashed #d9e5f8; border-radius: 12px; background: #f7faff; }
.tip-mark { display: grid; place-items: center; flex: none; width: 18px; height: 18px; margin-top: 1px; border: 1px solid #c9d9f2; border-radius: 50%; color: #7694c8; font: 650 11px/1 Georgia, serif; }
.side-tip strong { display: block; color: #4c6184; font-size: .75rem; font-weight: 650; line-height: 1.5; }
.side-tip p { margin: 2px 0 0; color: #8999b2; font-size: .69rem; line-height: 1.65; }
.side-foot { display: flex; align-items: flex-start; gap: 7px; margin-top: auto; padding-top: 16px; color: #95a3b9; font-size: .68rem; line-height: 1.6; }
.side-foot svg { flex: none; width: 13px; height: 13px; margin-top: 2px; color: #8ca3c8; }
.ticket-open { margin-left: auto; border: 0; background: transparent; color: #3b6ef5; font-size: .7rem; font-weight: 650; padding: 0; }
.ticket-open:hover:enabled { text-decoration: underline; }
.ticket-modal { position: fixed; inset: 0; z-index: 60; display: grid; place-items: center; padding: 24px; background: #0f1e3cb8; backdrop-filter: blur(3px); }
.ticket-dialog { width: min(620px, 100%); max-height: 86vh; display: flex; flex-direction: column; background: #fff; border-radius: 20px; box-shadow: 0 30px 70px #0b1c3d55; overflow: hidden; }
.dialog-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; padding: 22px 24px 16px; border-bottom: 1px solid #eef2f8; }
.dialog-kicker { margin: 0 0 5px; color: #3b6ef5; font-size: .7rem; font-weight: 700; letter-spacing: .08em; }
.dialog-head h2 { margin: 0; color: #16233f; font: 650 1.12rem/1.55 var(--serif); }
.dialog-meta { display: flex; align-items: center; gap: 10px; margin: 9px 0 0; color: #93a0b7; font-size: .72rem; }
.dialog-close { flex: none; width: 32px; height: 32px; border: 1px solid #dfe7f4; border-radius: 10px; background: #fff; color: #6b7c99; font-size: 1.1rem; line-height: 1; }
.dialog-error { margin: 12px 24px 0; padding: 9px 12px; border: 1px solid #f3c2bc; border-radius: 9px; background: #fdf3f2; color: #b42318; font-size: .8rem; }
.dialog-messages { flex: 1; display: flex; flex-direction: column; gap: 10px; padding: 18px 24px; overflow: auto; background: #f8faff; }
.dialog-empty { margin: 12px 0; color: #8a98b2; font-size: .82rem; text-align: center; }
.dialog-message { max-width: 86%; padding: 10px 13px; border: 1px solid #e2ebf8; border-radius: 13px; background: #fff; }
.dialog-message.from-student { align-self: flex-end; background: #edf3ff; border-color: #d3e1ff; }
.dialog-message header { display: flex; align-items: baseline; justify-content: space-between; gap: 12px; margin-bottom: 4px; }
.dialog-message strong { color: #2c3e5c; font-size: .74rem; }
.dialog-message time { color: #98a6bd; font-size: .66rem; }
.dialog-message p { margin: 0; color: #253753; font-size: .86rem; line-height: 1.7; white-space: pre-wrap; overflow-wrap: anywhere; }
.dialog-actions { display: flex; gap: 10px; padding: 14px 24px 0; border-top: 1px solid #eef2f8; }
.dialog-actions { align-items: center; flex-wrap: wrap; }
.dialog-guidance { flex: 1; min-width: 190px; color: #7c8aa6; font-size: .76rem; line-height: 1.6; }
.dialog-btn.danger { color: #b42318; border-color: #f3c2bc; background: #fff; }
.dialog-btn.danger:hover:enabled { color: #912018; border-color: #e99a92; background: #fff5f4; }
.dialog-btn { border: 1px solid #d5e0f2; background: #fff; color: #3c4f76; border-radius: 9px; padding: 7px 14px; font-size: .78rem; font-weight: 600; }
.dialog-btn:hover:enabled { border-color: #7ea6f8; background: #f4f8ff; }
.dialog-composer { padding: 12px 24px 20px; }
.dialog-composer label { display: block; color: #44557a; font-size: .8rem; font-weight: 650; margin-bottom: 6px; }
.dialog-composer textarea { width: 100%; resize: vertical; min-height: 64px; border: 1px solid #d7e1f1; border-radius: 11px; background: #fbfcff; color: #1c2b4a; padding: 10px 12px; font-size: .85rem; line-height: 1.65; }
.dialog-composer textarea:focus { outline: none; border-color: #6b95fb; background: #fff; box-shadow: 0 0 0 3px #3b6ef521; }
.dialog-composer-foot { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-top: 8px; }
.dialog-composer-foot small { color: #99a6bb; font-size: .69rem; }
.dialog-send { border: 0; border-radius: 9px; padding: 8px 18px; background: linear-gradient(135deg, #3b6ef5, #5b86f7); color: #fff; font-size: .82rem; font-weight: 650; }
.dialog-send:disabled { opacity: .55; }
.ticket-filters { display: flex; flex-wrap: wrap; gap: 5px; margin-top: 12px; }
.ticket-filters button { display: inline-flex; align-items: center; gap: 4px; padding: 4px 8px; border: 1px solid #e0e9f5; border-radius: 999px; background: #fbfcff; color: #7588a6; font-size: .64rem; line-height: 1.5; transition: border-color .15s, background .15s, color .15s; }
.ticket-filters button b { font-size: .6rem; font-weight: 650; opacity: .72; }
.ticket-filters button:hover { border-color: #b7cdf3; color: #375ec6; }
.ticket-filters button.active { border-color: #3b6ef5; background: #3b6ef5; color: #fff; box-shadow: 0 4px 10px #3b6ef52e; }
.ticket-latest { display: -webkit-box; margin: 9px 0 0; padding: 7px 9px; overflow: hidden; border-radius: 8px; background: #f5f8fe; color: #657895; font-size: .69rem; line-height: 1.65; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow-wrap: anywhere; }
.ticket-latest span { margin-right: 6px; color: #3e63c3; font-size: .62rem; font-weight: 650; }
.ticket-progress { display: flex; align-items: center; gap: 5px; padding: 14px 24px 4px; background: #fff; }
.progress-step { display: flex; flex: none; flex-direction: column; align-items: center; gap: 4px; }
.progress-node { display: grid; place-items: center; width: 23px; height: 23px; border: 1.5px solid #d5e0ef; border-radius: 50%; background: #fff; color: #9aaac0; font-size: .62rem; font-weight: 700; line-height: 1; }
.progress-step small { color: #8f9eb4; font-size: .62rem; line-height: 1.3; white-space: nowrap; }
.progress-step.reached .progress-node { border-color: #4d7bf2; background: #4d7bf2; color: #fff; }
.progress-step.reached small { color: #3e5e9b; font-weight: 600; }
.progress-step.current .progress-node { box-shadow: 0 0 0 3px #3b6ef520; }
.progress-line { flex: 1; height: 1.5px; margin-top: -16px; border-radius: 2px; background: #e0e8f3; }
.progress-line.reached { background: #7da0f5; }
.progress-withdrawn { margin: 0; padding: 13px 24px 0; color: #76869e; font-size: .74rem; }
.dialog-notice { margin: 12px 24px 0; padding: 9px 12px; border: 1px solid #c5e8d5; border-radius: 9px; background: #f0fbf5; color: #1c6b4b; font-size: .8rem; }

@media (max-width: 1280px) {
  .dept-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 1150px) {
  .consult-banner { flex-direction: column; align-items: flex-start; gap: 20px; }
  .consult-journey { grid-template-columns: repeat(3, minmax(0, 1fr)); width: 100%; }
  .consult-journey li { align-items: flex-start; }
  .consult-journey small { white-space: normal; }
  .consult-layout { grid-template-columns: 1fr; }
  .consult-side { min-height: 310px; }
  .side-empty { min-height: 175px; }
  .ticket-list { max-height: none; }
}
@media (max-width: 680px) {
  .consult-page { padding-top: 18px; }
  .consult-banner { gap: 18px; padding: 24px 20px; border-radius: 20px; }
  .consult-banner h1 { font-size: 1.9rem; }
  .consult-journey { grid-template-columns: 1fr; gap: 8px; padding: 12px 14px; }
  .consult-layout { gap: 16px; margin-top: 16px; }
  .consult-form, .consult-side { padding: 20px 18px; border-radius: 18px; }
  .dept-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; }
  .dept-option { padding: 11px 11px 10px; }
  .dept-copy strong { font-size: .79rem; }
  .dept-copy small { font-size: .64rem; }
  .form-mark { width: 38px; height: 38px; border-radius: 12px; }
  .form-actions { flex-direction: column; align-items: stretch; gap: 12px; }
  .consult-submit { width: 100%; }
  .form-actions p { justify-content: center; }
  .consult-side { min-height: 0; }
  .side-empty { min-height: 190px; }
}
@media (max-width: 1180px) and (min-width: 941px) {
  .workspace.student-workspace { grid-template-columns: 230px minmax(0, 1fr); }
  .student-workspace .student-main { padding-inline: 30px; }
  .student-rail { padding-inline: 14px; }
  .student-workspace .student-rail .brand { font-size: .97rem; gap: 8px; padding-inline: 4px; }
  .student-workspace .student-rail nav button { padding-inline: 10px; gap: 8px; }
  .nav-copy small { font-size: .56rem; }
}
@media (max-width: 940px) {
  .workspace.student-workspace { display: block; }
  .student-workspace .student-rail { position: sticky; top: 0; z-index: 50; display: grid; grid-template-columns: auto minmax(0, 1fr) auto; align-items: center; gap: 12px; width: 100%; height: auto; padding: 11px 18px; overflow: hidden; border-radius: 0 0 18px 18px; box-shadow: 0 8px 24px #2a4a8420; }
  .student-workspace .student-rail .brand { gap: 8px; padding: 0; font-size: 1rem; }
  .brand-sub, .rail-caption, .rail-tip { display: none; }
  .student-workspace .student-rail nav { flex-direction: row; justify-content: center; gap: 3px; min-width: 0; margin: 0; }
  .student-workspace .student-rail nav button { flex: 0 1 auto; width: auto; gap: 6px; padding: 8px 11px; border-radius: 10px; white-space: nowrap; }
  .student-workspace .student-rail .nav-icon { width: 26px; height: 26px; border-radius: 8px; background: transparent; }
  .student-workspace .student-rail .nav-icon svg { width: 17px; height: 17px; }
  .nav-copy small { display: none; }
  .nav-copy strong { font-size: .77rem; }
  .student-workspace .student-rail .account { gap: 3px; padding: 0; border: 0; }
  .student-workspace .student-rail .account .avatar { width: 31px; height: 31px; border-radius: 10px; font-size: .85rem; }
  .account-copy { display: none; }
  .student-workspace .student-rail .account .logout-btn { padding: 6px; }
  .student-workspace .student-rail .account .logout-btn span { display: none; }
  .student-workspace .student-main { padding: 0 22px 48px; }
  .student-topbar { min-height: 55px; }
}
@media (max-width: 680px) {
  .student-workspace .student-rail { grid-template-columns: minmax(0, 1fr) auto; gap: 8px 10px; padding: 10px 13px 8px; border-radius: 0 0 16px 16px; }
  .student-workspace .student-rail .brand { font-size: .94rem; padding-bottom: 2px; }
  .student-workspace .student-rail .brand .mark { width: 23px; height: 23px; transform: scale(.88); transform-origin: left center; }
  .student-workspace .student-rail .account { padding: 0; }
  .student-workspace .student-rail nav { grid-column: 1 / -1; grid-row: 2; justify-content: stretch; gap: 2px; }
  .student-workspace .student-rail nav button { flex: 1 1 0; justify-content: center; gap: 3px; padding: 8px 3px; border-radius: 9px; }
  .student-workspace .student-rail .nav-icon { display: none; }
  .nav-copy { flex: 0 1 auto; }
  .nav-copy strong { font-size: .75rem; }
  .nav-count { min-width: 17px; height: 17px; padding: 0 4px; font-size: .56rem; }
  .student-workspace .student-main { padding: 0 14px 38px; }
  .student-topbar { min-height: 48px; }
  .student-crumb { font-size: .68rem; gap: 6px; }
  .topbar-right { gap: 7px; font-size: .61rem; }
  .online-indicator { padding: 3px 8px; }
  .topbar-date { display: none; }
  .dialog-head { padding: 18px 18px 14px; }
  .ticket-progress { padding-inline: 18px; gap: 3px; }
  .dialog-messages { padding: 15px 18px; }
  .dialog-actions { padding: 12px 18px 0; }
  .dialog-composer { padding: 12px 18px 18px; }
  .dialog-notice, .dialog-error { margin-inline: 18px; }
  .ticket-latest { margin-top: 7px; }
}
</style>
