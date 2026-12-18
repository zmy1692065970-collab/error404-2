<script setup>
import { ref } from 'vue'

import { api } from './modules/platform/module.js'
import ChatPanel from './modules/chat/ChatPanel.vue'
import { closeTicket, createTicket, departmentOptions, getTicket, listTickets, reopenTicket, sendTicketMessage } from './modules/tickets/module.js'

defineProps({ student: Object })
const emit = defineEmits(['logout'])
const pages = ['在线问答', '问答记录', '人工咨询']
const page = ref(pages[0])
const summary = ref(''), department = ref('学生事务中心'), consent = ref(false)
const summaryInput = ref(null)
const chatBusy = ref(false), tickets = ref([])
const busy = ref(false), error = ref(''), notice = ref('')
const activeTicket = ref(null), activeMessages = ref([]), replyDraft = ref(''), ticketBusy = ref(false), ticketError = ref('')

const timeFormat = new Intl.DateTimeFormat('zh-CN', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit', hour12: false })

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
async function logout() {
  await run(async () => { await api('auth/logout', {}); emit('logout') })
}
function navigate(next) {
  if (busy.value) return
  page.value = next; notice.value = ''; error.value = ''
  if (next === '人工咨询') run(async () => { tickets.value = await listTickets() })
}
function transfer(question) {
  summary.value = question; consent.value = false
  navigate('人工咨询')
}
function submitTicket() {
  run(async () => {
    const created = await createTicket({ text: summary.value.trim(), department: department.value, consent: consent.value })
    tickets.value.unshift(created); summary.value = ''; consent.value = false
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
  if (status === '已关闭' || status === '已解决' || status === '已完成') return 'done'
  if (status === '已受理' || status === '处理中' || status === '已回复') return 'active'
  return 'waiting'
}
function focusComposer() {
  summaryInput.value?.focus()
}

async function openTicket(ticket) {
  if (ticketBusy.value) return
  ticketBusy.value = true; ticketError.value = ''
  try {
    const detail = await getTicket(ticket.id)
    activeTicket.value = detail.ticket; activeMessages.value = detail.messages
    replyDraft.value = ''
  } catch (failure) {
    ticketError.value = failure.message || '暂时无法读取咨询单，请稍后重试。'
  } finally { ticketBusy.value = false }
}
function closeDetail() {
  if (ticketBusy.value) return
  activeTicket.value = null; activeMessages.value = []; ticketError.value = ''
}
async function refreshTicket() {
  if (!activeTicket.value) return
  const detail = await getTicket(activeTicket.value.id)
  activeTicket.value = detail.ticket; activeMessages.value = detail.messages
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
function sendReply() {
  const body = replyDraft.value.trim()
  if (!body) return
  ticketAction(async () => {
    await sendTicketMessage(activeTicket.value.id, body)
    replyDraft.value = ''
    await refreshTicket()
  })
}
</script>

<template>
  <div class="workspace">
    <aside class="rail"><div class="brand"><span class="mark" aria-hidden="true"><i></i><i></i><i></i></span>校园事务服务台</div>
      <nav aria-label="学生服务"><button v-for="(p,index) in pages" :key="p" :aria-current="page === p ? 'page' : undefined" :disabled="busy || chatBusy" @click="navigate(p)"><span class="nav-icon" aria-hidden="true">{{ ['✦','◷','✉'][index] }}</span>{{ p }}</button></nav>
      <div class="account"><span class="avatar" aria-hidden="true">{{ student.username[0].toUpperCase() }}</span><div><small>学生账号</small><strong>{{ student.username }}</strong></div><button :disabled="busy || chatBusy" @click="logout">退出</button></div>
    </aside>
    <main class="desk"><div class="breadcrumb">学生服务 <span>/</span> {{ page }}</div>
    <p v-if="error" role="alert" class="alert">{{ error }} <button v-if="page !== pages[0]" @click="navigate(page)">重新加载</button></p>
    <div v-show="page !== pages[2]"><ChatPanel :page="page" @transfer="transfer" @navigate="navigate" @busy="chatBusy = $event" /></div>
    <template v-if="page === pages[2]">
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

            <div v-if="tickets.length" class="ticket-list">
              <article v-for="t in tickets" :key="t.id" class="consult-ticket">
                <div class="ticket-meta">
                  <span class="ticket-status" :class="statusTone(t.status)"><i aria-hidden="true"></i>{{ t.status }}</span>
                  <time :datetime="t.createdAt">{{ formatTime(t.createdAt) }}</time>
                </div>
                <p class="ticket-dept">{{ t.department }}</p>
                <h3>{{ t.text }}</h3>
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
          <p v-if="ticketError" role="alert" class="dialog-error">{{ ticketError }}</p>
          <div class="dialog-messages" aria-live="polite">
            <p v-if="!activeMessages.length" class="dialog-empty">客服还没有回复。你可以继续补充信息，回复会显示在这里。</p>
            <article v-for="m in activeMessages" :key="m.id" class="dialog-message" :class="m.authorKind === 'AGENT' ? 'from-agent' : 'from-student'">
              <header><strong>{{ m.authorKind === 'AGENT' ? `${m.authorName || '客服'} · 客服` : '我' }}</strong><time :datetime="m.createdAt">{{ formatTime(m.createdAt) }}</time></header>
              <p>{{ m.body }}</p>
            </article>
          </div>
          <div class="dialog-actions">
            <button v-if="activeTicket.status !== '已关闭'" type="button" class="dialog-btn" :disabled="ticketBusy" @click="ticketAction(async () => { await closeTicket(activeTicket.id); await refreshTicket(); notice = '已将咨询单标记为已解决。' })">确认已解决</button>
            <button v-else type="button" class="dialog-btn" :disabled="ticketBusy" @click="ticketAction(async () => { await reopenTicket(activeTicket.id); await refreshTicket(); notice = '已重新开启咨询单。' })">重新开启</button>
          </div>
          <form class="dialog-composer" @submit.prevent="sendReply">
            <label for="ticket-reply">补充说明</label>
            <textarea id="ticket-reply" v-model="replyDraft" :disabled="ticketBusy || activeTicket.status === '已关闭'" maxlength="1000" rows="2" :placeholder="activeTicket.status === '已关闭' ? '咨询单已关闭，重新开启后可继续补充。' : '补充时间、地点或新的情况…'"></textarea>
            <div class="dialog-composer-foot">
              <small>{{ replyDraft.length }} / 1000</small>
              <button type="submit" class="dialog-send" :disabled="ticketBusy || !replyDraft.trim() || activeTicket.status === '已关闭'">{{ ticketBusy ? '发送中…' : '发送' }}</button>
            </div>
          </form>
        </section>
      </div>
    </template>
  </main></div>
</template>

<style scoped>
.consult-page { padding-top: clamp(18px, 2vw, 24px) }
.consult-banner { position: relative; isolation: isolate; overflow: hidden; display: flex; align-items: center; justify-content: space-between; gap: 40px; min-height: 196px; padding: clamp(26px, 2.7vw, 36px) clamp(26px, 3.3vw, 44px); border-radius: 24px; color: #fff; background: radial-gradient(circle at 88% 8%, #7eabff5c 0%, transparent 36%), linear-gradient(125deg, #15284c 0%, #1c3973 52%, #2c58bb 100%); box-shadow: 0 22px 46px #1f3f862e; }
.consult-banner::before { content: ''; position: absolute; z-index: 0; right: -74px; top: -138px; width: 360px; height: 360px; border: 1px solid #ffffff24; border-radius: 50%; box-shadow: 0 0 0 36px #ffffff0a, 0 0 0 72px #ffffff06; pointer-events: none; }
.consult-banner::after { content: ''; position: absolute; z-index: 0; left: 37%; bottom: -150px; width: 300px; height: 300px; border-radius: 50%; background: radial-gradient(circle, #9cb8ff30 0%, transparent 66%); pointer-events: none; }
.consult-hero-copy, .consult-journey { position: relative; z-index: 1; min-width: 0; }
.consult-kicker { display: inline-flex; align-items: center; gap: 9px; margin: 0 0 7px; color: #b9d0ff; font-size: .72rem; font-weight: 700; letter-spacing: .18em; }
.consult-kicker::before { content: ''; width: 16px; height: 1px; background: currentColor; opacity: .8; }
.consult-banner h1 { margin: 0; color: #fff; font: 700 clamp(2.05rem, 2.9vw, 2.8rem)/1.27 var(--serif); letter-spacing: .015em; text-wrap: balance; }
.consult-banner h1 em { color: #ffd598; font-style: normal; }
.consult-hero-copy>p:last-child { max-width: 43em; margin: 10px 0 0; color: #c6d7f6; font-size: .88rem; line-height: 1.75; }
.consult-hero-copy>p:last-child span { white-space: nowrap; }
.consult-journey { display: grid; flex: none; gap: 9px; width: 248px; margin: 0; padding: 14px 16px; list-style: none; border: 1px solid #ffffff24; border-radius: 16px; background: #ffffff13; backdrop-filter: blur(8px); }
.consult-journey li { display: flex; align-items: center; gap: 10px; }
.consult-journey b { display: grid; place-items: center; flex: none; width: 27px; height: 27px; border-radius: 8px; background: #ffffff1a; color: #cfe0ff; font: 650 .65rem/1 ui-monospace, Consolas, monospace; }
.consult-journey span { display: flex; flex-direction: column; gap: 1px; min-width: 0; }
.consult-journey strong { color: #fff; font-size: .8rem; font-weight: 600; line-height: 1.35; }
.consult-journey small { overflow: hidden; color: #adc3ea; font-size: .68rem; line-height: 1.4; text-overflow: ellipsis; white-space: nowrap; }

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
</style>
