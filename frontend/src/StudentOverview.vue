<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'

import { readHistory } from './modules/chat/module.js'
import { listTickets } from './modules/tickets/module.js'

const props = defineProps({ student: { type: Object, required: true }, profile: { type: Object, default: null } })
const emit = defineEmits(['navigate', 'ask', 'open-ticket', 'data'])
const displayName = computed(() => props.profile?.name?.trim() || props.student.username)

const quickTopics = [
  { name: '校园卡', desc: '丢失、挂失与补办', question: '校园卡丢了怎么办？', mark: '卡', tone: 'blue' },
  { name: '教务', desc: '在读证明申请', question: '怎么申请在读证明？', mark: '教', tone: 'violet' },
  { name: '后勤', desc: '宿舍设施报修', question: '宿舍设施坏了怎么报修？', mark: '修', tone: 'green' },
  { name: '学生事务', desc: '学生证遗失补办', question: '学生证丢了怎么补办？', mark: '证', tone: 'amber' }
]
const heroSuggestions = ['校园卡丢了怎么办？', '怎么申请在读证明？', '宿舍设施坏了怎么报修？']

const history = ref([])
const tickets = ref([])
const draft = ref('')
const loading = ref(true)
const loaded = ref(false)
const error = ref('')
let alive = true

const hour = new Date().getHours()
const greeting = hour < 11 ? '早上好' : hour < 14 ? '中午好' : hour < 18 ? '下午好' : '晚上好'
const today = new Intl.DateTimeFormat('zh-CN', { month: 'long', day: 'numeric', weekday: 'long' }).format(new Date())
const timeFormat = new Intl.DateTimeFormat('zh-CN', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit', hour12: false })

const answeredCount = computed(() => history.value.filter(item => item.kind === 'ANSWERED').length)
const openTickets = computed(() => tickets.value.filter(item => !['已关闭', '已撤销'].includes(item.status)).length)
const closedTickets = computed(() => tickets.value.filter(item => item.status === '已关闭').length)
const recentItems = computed(() => [
  ...history.value.slice(0, 4).map(item => ({
    key: 'question-' + item.id, type: 'question', title: item.text,
    time: item.answeredAt, tag: item.kind === 'ANSWERED' ? '已回答' : '待补充 / 转人工',
    tone: item.kind === 'ANSWERED' ? 'green' : 'amber', source: '智能问答'
  })),
  ...tickets.value.slice(0, 4).map(item => ({
    key: 'ticket-' + item.id, type: 'ticket', title: item.text, time: item.updatedAt || item.createdAt,
    tag: item.status, tone: ['已关闭', '已回复'].includes(item.status) ? 'green' : ['已撤销'].includes(item.status) ? 'muted' : 'amber',
    source: item.department, ticket: item
  }))
].sort((left, right) => new Date(right.time || 0) - new Date(left.time || 0)).slice(0, 4))

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [questionList, ticketList] = await Promise.all([readHistory(), listTickets()])
    if (!alive) return
    history.value = questionList
    tickets.value = ticketList
    loaded.value = true
    emit('data', { history: questionList, tickets: ticketList })
  } catch {
    if (alive) error.value = '暂时无法加载服务概览，请稍后重试。'
  } finally {
    if (alive) loading.value = false
  }
}

function ask(question) {
  const text = String(question || '').trim()
  if (text) emit('ask', text)
}
function openRecent(item) {
  if (item.type === 'ticket') emit('open-ticket', item.ticket)
  else emit('navigate', '问答记录')
}
function formatTime(value) {
  const date = value ? new Date(value) : null
  return date && !Number.isNaN(date.getTime()) ? timeFormat.format(date) : '刚刚'
}

onMounted(load)
onBeforeUnmount(() => { alive = false })
</script>

<template>
  <div class="overview-page">
    <section class="overview-hero">
      <div class="hero-copy">
        <p class="hero-eyebrow"><span aria-hidden="true"></span>一站式学生服务</p>
        <h1>{{ greeting }}，<em>{{ displayName }}</em></h1>
        <p class="hero-lead">今天想办哪件事？查办事指引、回顾问答，或者把没解决的问题交给人工客服，都可以从这里开始。</p>
        <button type="button" class="hero-profile-link" @click="emit('navigate', '个人资料')">{{ props.profile?.name?.trim() ? '编辑个人资料' : '完善个人资料' }}<span aria-hidden="true">→</span></button>
        <form class="hero-ask" @submit.prevent="ask(draft)">
          <span class="ask-icon" aria-hidden="true">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M21 12a8.5 8.5 0 0 1-8.5 8.5H5l-2 1 1.3-4.1A8.5 8.5 0 1 1 21 12Z"/><path d="M8.5 12h.01M12.5 12h.01M16.5 12h.01"/></svg>
          </span>
          <input v-model="draft" aria-label="输入校园事务问题" maxlength="500" placeholder="描述你遇到的校园事务问题，例如：校园卡丢了怎么办？">
          <button type="submit" :disabled="!draft.trim()">开始提问<span aria-hidden="true">→</span></button>
        </form>
        <div class="hero-suggestions" aria-label="热门问题">
          <span>大家常问</span>
          <button v-for="question in heroSuggestions" :key="question" type="button" @click="ask(question)">{{ question }}</button>
        </div>
      </div>
      <div class="hero-visual" aria-hidden="true">
        <div class="orbit orbit-one"></div>
        <div class="orbit orbit-two"></div>
        <article class="glass-card">
          <header><span class="glass-spark">✦</span><span>校园事务小助手</span><i></i><i></i><i></i></header>
          <p class="glass-question">校园卡丢了怎么办？</p>
          <div class="glass-answer">
            <p>先办理挂失，再按校区查看补卡材料与办理地点。</p>
            <footer><span class="book-dot"></span><span><small>资料来源</small><strong>校园卡挂失指南</strong></span><em>v1.0</em></footer>
          </div>
        </article>
        <span class="float-chip chip-source"><b>✓</b> 来源可查</span>
        <span class="float-chip chip-human"><b>↗</b> 可转人工</span>
      </div>
    </section>

    <p v-if="error" role="alert" class="overview-error">{{ error }}<button type="button" @click="load">重新加载</button></p>

    <div class="overview-grid">
      <section class="services-panel" aria-labelledby="student-services-title">
        <header class="panel-head">
          <div><p>我的服务</p><h2 id="student-services-title">今天需要什么帮助？</h2></div>
          <span class="today-label">{{ today }}</span>
        </header>
        <div class="service-grid">
          <button type="button" class="service-card tone-blue" @click="emit('navigate', '在线问答')">
            <span class="service-icon" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M21 11.5a8.4 8.4 0 0 1-8.5 8.3H4l-1.8.9 1.2-3.7A8.4 8.4 0 1 1 21 11.5Z"/><path d="m9.3 8.2 1.2-.6 1.1 2.7-1 .8a7.3 7.3 0 0 0 2.4 2.4l.8-1 2.8 1.1-.6 1.2a1.5 1.5 0 0 1-1.6.8 9.2 9.2 0 0 1-6.6-6.1 1.5 1.5 0 0 1 .8-1.5Z"/></svg></span>
            <span class="service-copy"><small>SMART Q&amp;A</small><strong>智能问答</strong><span>查已审核办事资料，回答带来源、版本与适用范围。</span></span>
            <span class="service-row"><span class="service-meta"><b>{{ loading ? '…' : history.length }}</b> 条问答记录</span><i aria-hidden="true">→</i></span>
          </button>
          <button type="button" class="service-card tone-violet" @click="emit('navigate', '问答记录')">
            <span class="service-icon" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M4 5.5A2.5 2.5 0 0 1 6.5 3h9L20 7.5v11A2.5 2.5 0 0 1 17.5 21h-11A2.5 2.5 0 0 1 4 18.5v-13Z"/><path d="M15 3v5h5M8 12h8M8 16h6"/></svg></span>
            <span class="service-copy"><small>MY HISTORY</small><strong>问答记录</strong><span>回看历史答复与引用依据，搜索记录并补充反馈。</span></span>
            <span class="service-row"><span class="service-meta"><b>{{ loading ? '…' : answeredCount }}</b> 条已回答</span><i aria-hidden="true">→</i></span>
          </button>
          <button type="button" class="service-card tone-teal" @click="emit('navigate', '人工咨询')">
            <span class="service-icon" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M3.5 7.5h17v11h-17z"/><path d="m4 8 8 6 8-6"/><path d="M8.5 3.5h7"/></svg></span>
            <span class="service-copy"><small>HUMAN SUPPORT</small><strong>人工咨询</strong><span>选择承接部门，提交问题并追踪受理与回复进度。</span></span>
            <span class="service-row"><span class="service-meta"><b>{{ loading ? '…' : openTickets }}</b> 条进行中<span v-if="closedTickets"> · {{ closedTickets }} 条已解决</span></span><i aria-hidden="true">→</i></span>
          </button>
        </div>
      </section>

      <section class="recent-panel" aria-labelledby="recent-activity-title">
        <header class="panel-head">
          <div><p>最近动态</p><h2 id="recent-activity-title">你的服务足迹</h2></div>
          <button type="button" class="refresh-btn" :disabled="loading" aria-label="刷新最近动态" @click="load">
            <svg :class="{ spinning: loading }" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M20 11a8 8 0 0 0-14.5-4M4 4v5h5M4 13a8 8 0 0 0 14.5 4M20 20v-5h-5"/></svg>
          </button>
        </header>
        <div v-if="loading && !loaded" class="recent-loading" role="status"><span></span><span></span><span></span><span class="sr">正在加载…</span></div>
        <div v-else-if="!recentItems.length" class="recent-empty">
          <span aria-hidden="true">✦</span><strong>还没有服务记录</strong><p>从上方输入框问一句，第一条记录就会出现在这里。</p>
        </div>
        <div v-else class="activity-list">
          <button v-for="item in recentItems" :key="item.key" type="button" class="activity-item" @click="openRecent(item)">
            <span class="activity-mark" :class="item.type" aria-hidden="true">{{ item.type === 'ticket' ? '咨' : '问' }}</span>
            <span class="activity-copy"><strong>{{ item.title }}</strong><span>{{ item.source }} · {{ formatTime(item.time) }}</span></span>
            <em :class="item.tone">{{ item.tag }}</em>
          </button>
        </div>
      </section>
    </div>

    <section class="topic-panel" aria-labelledby="popular-topics-title">
      <header class="panel-head">
        <div><p>快捷办理</p><h2 id="popular-topics-title">你可能正在办这些事</h2></div>
        <span class="topic-note">点击即可直接提问</span>
      </header>
      <div class="topic-cards">
        <button v-for="topic in quickTopics" :key="topic.question" type="button" class="overview-topic" :class="'tone-' + topic.tone" @click="ask(topic.question)">
          <span class="topic-mark" aria-hidden="true">{{ topic.mark }}</span>
          <span class="topic-copy"><small>{{ topic.name }}</small><strong>{{ topic.desc }}</strong></span>
          <span class="topic-go" aria-hidden="true">↗</span>
        </button>
      </div>
    </section>
  </div>
</template>

<style scoped>
.overview-page { padding-top: clamp(16px, 2vw, 24px); }
.overview-hero { position: relative; isolation: isolate; overflow: hidden; display: grid; grid-template-columns: minmax(0, 1.45fr) minmax(260px, .72fr); align-items: center; gap: 24px; min-height: 318px; padding: clamp(30px, 3.5vw, 46px) clamp(28px, 3.6vw, 50px); border: 1px solid #d7e6fb; border-radius: 28px; color: #1b3153; background: radial-gradient(circle at 82% 13%, #c5daffa6 0%, transparent 34%), radial-gradient(circle at 12% 110%, #e2d6ff85 0%, transparent 36%), linear-gradient(126deg, #edf5ff 0%, #f8fbff 52%, #eaf2ff 100%); box-shadow: 0 22px 48px #315ba324; }
.overview-hero::before { content: ''; position: absolute; z-index: -1; inset: 0; opacity: .24; background-image: radial-gradient(#6fa0e5 1px, transparent 1px); background-size: 24px 24px; mask-image: linear-gradient(90deg, transparent 20%, #000 100%); pointer-events: none; }
.hero-copy { min-width: 0; position: relative; z-index: 2; }
.hero-eyebrow { display: inline-flex; align-items: center; gap: 8px; margin: 0 0 10px; padding: 5px 11px; border: 1px solid #bfd2f3; border-radius: 999px; background: #ffffffdb; color: #3d66b0; font-size: .72rem; font-weight: 600; letter-spacing: .09em; box-shadow: 0 4px 10px #345daa12; }
.hero-eyebrow span { width: 6px; height: 6px; border-radius: 50%; background: #1aa47d; box-shadow: 0 0 0 4px #1aa47d29; }
.overview-hero h1 { margin: 0; color: #142b4b; font: 700 clamp(2.1rem, 3vw, 3rem)/1.3 var(--serif); letter-spacing: .015em; }
.overview-hero h1 em { color: #c57d1c; font-style: normal; }
.hero-lead { max-width: 42em; margin: 10px 0 0; color: #526b90; font-size: .9rem; line-height: 1.8; }
.hero-profile-link { display: inline-flex; align-items: center; gap: 5px; margin-top: 9px; padding: 0; border: 0; background: transparent; color: #315fd5; font-size: .78rem; font-weight: 650; }
.hero-profile-link:hover span { transform: translateX(3px); }
.hero-profile-link span { transition: transform .16s ease; }
.hero-ask { display: flex; align-items: center; gap: 8px; margin-top: 22px; padding: 7px 7px 7px 16px; border: 1px solid #cbddf5; border-radius: 15px; background: #fff; box-shadow: 0 14px 32px #315ba326; }
.ask-icon { display: grid; place-items: center; flex: none; width: 26px; height: 26px; color: #4b73e9; }
.ask-icon svg { width: 21px; height: 21px; }
.hero-ask input { flex: 1; min-width: 0; height: 40px; border: 0; outline: 0; background: transparent; color: #1a2b4b; font-size: .89rem; }
.hero-ask input::placeholder { color: #8797b0; }
.hero-ask:focus-within { box-shadow: 0 0 0 4px #7ea6f540, 0 14px 32px #315ba326; }
.hero-ask button { display: inline-flex; align-items: center; gap: 7px; flex: none; padding: 11px 18px; border: 0; border-radius: 10px; background: linear-gradient(135deg, #ffd48b, #ffb65a); color: #27324d; font-size: .85rem; font-weight: 700; box-shadow: 0 7px 18px #f6a63c40; transition: transform .16s ease, filter .16s ease; }
.hero-ask button:hover:enabled { transform: translateY(-1px); filter: brightness(1.05); }
.hero-ask button:disabled { opacity: .62; box-shadow: none; }
.hero-suggestions { display: flex; flex-wrap: wrap; align-items: center; gap: 7px 8px; margin-top: 13px; }
.hero-suggestions>span { color: #5c77a1; font-size: .7rem; margin-right: 2px; }
.hero-suggestions button { padding: 4px 10px; border: 1px solid #cfdff3; border-radius: 999px; background: #ffffffb8; color: #3d5b91; font-size: .72rem; line-height: 1.55; transition: background .16s, border-color .16s, color .16s; }
.hero-suggestions button:hover { background: #fff; border-color: #9ebcee; color: #2c5bc4; }
.hero-visual { position: relative; min-width: 0; height: 232px; }
.orbit { position: absolute; border-radius: 50%; border: 1px solid #8eb1ea55; pointer-events: none; }
.orbit-one { width: 270px; height: 270px; right: -70px; top: -55px; box-shadow: 0 0 0 28px #ffffff8a, inset 0 0 45px #9cc3ff4a; }
.orbit-two { width: 120px; height: 120px; left: -24px; bottom: -65px; background: #a8c4ff30; }
.glass-card { position: absolute; z-index: 2; top: 10px; left: 6px; right: 6px; padding: 18px 18px 16px; border: 1px solid #ffffffd9; border-radius: 19px; background: linear-gradient(145deg, #ffffffe6, #f3f8ffe0); box-shadow: 0 22px 34px #34568f29; backdrop-filter: blur(10px); transform: rotate(-2deg); }
.glass-card header { display: flex; align-items: center; gap: 6px; color: #3d5d97; font-size: .71rem; font-weight: 600; letter-spacing: .03em; }
.glass-spark { display: grid; place-items: center; width: 22px; height: 22px; border-radius: 7px; background: #e9f1ff; color: #d38a21; }
.glass-card header i { width: 4px; height: 4px; border-radius: 50%; background: #aab9d3; margin-left: 2px; }
.glass-card header i:first-of-type { margin-left: auto; }
.glass-question { margin: 14px 0 9px; color: #182d4d; font: 650 1.02rem/1.5 var(--serif); }
.glass-answer { padding: 10px 11px; border: 1px solid #d5e1f4; border-radius: 11px; background: #eaf2ff; }
.glass-answer>p { margin: 0 0 10px; color: #3d5478; font-size: .71rem; line-height: 1.7; }
.glass-answer footer { display: flex; align-items: center; gap: 7px; }
.book-dot { width: 20px; height: 20px; border-radius: 6px; background: #ffd58a; box-shadow: inset 0 0 0 5px #e9ad4d; }
.glass-answer footer span:nth-child(2) { display: flex; flex-direction: column; min-width: 0; }
.glass-answer small { color: #6e87ad; font-size: .56rem; line-height: 1.3; }
.glass-answer strong { overflow: hidden; color: #233a5e; font-size: .66rem; font-weight: 600; line-height: 1.45; text-overflow: ellipsis; white-space: nowrap; }
.glass-answer em { margin-left: auto; color: #6d86ad; font-size: .6rem; font-style: normal; }
.float-chip { position: absolute; z-index: 3; display: inline-flex; align-items: center; gap: 5px; padding: 6px 11px; border: 1px solid #fff; border-radius: 10px; background: #fff; color: #234072; font-size: .67rem; font-weight: 650; box-shadow: 0 11px 24px #36598f29; }
.float-chip b { display: grid; place-items: center; width: 15px; height: 15px; border-radius: 50%; background: #dff8ee; color: #1e9868; font-size: .6rem; }
.chip-source { right: -5px; top: 0; transform: rotate(4deg); }
.chip-human { left: -10px; bottom: 0; transform: rotate(2deg); }
.chip-human b { color: #4f64df; background: #e9edff; }

.overview-error { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin: 16px 0 0; padding: 11px 15px; border: 1px solid #f3c2bc; border-radius: 12px; background: #fff5f4; color: #a2342a; font-size: .82rem; }
.overview-error button { border: 0; background: transparent; color: #b03a2e; font-size: .78rem; font-weight: 650; text-decoration: underline; }
.overview-grid { display: grid; grid-template-columns: minmax(0, 1.5fr) minmax(300px, .78fr); gap: 22px; align-items: stretch; margin-top: 22px; }
.services-panel, .recent-panel, .topic-panel { min-width: 0; border: 1px solid #e0e9f6; border-radius: 22px; background: #fff; box-shadow: 0 15px 38px #29417312; }
.services-panel { padding: 22px 24px 24px; }
.recent-panel { display: flex; flex-direction: column; padding: 22px 22px 17px; }
.panel-head { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.panel-head p { margin: 0 0 3px; color: #3d6df1; font-size: .66rem; font-weight: 700; letter-spacing: .14em; }
.panel-head h2 { margin: 0; color: #182843; font: 650 1.13rem/1.45 var(--serif); }
.today-label { flex: none; padding: 5px 10px; border: 1px solid #e1e9f6; border-radius: 9px; background: #f8faff; color: #7b8ba7; font-size: .68rem; white-space: nowrap; }
.service-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; margin-top: 17px; }
.service-card { display: flex; flex-direction: column; align-items: flex-start; min-width: 0; min-height: 203px; padding: 17px 16px 14px; border: 1px solid #e2eaf6; border-radius: 17px; background: linear-gradient(160deg, #fbfdff, #f4f8ff); color: #223553; text-align: left; transition: transform .18s ease, box-shadow .18s ease, border-color .18s ease; }
.service-card:hover { transform: translateY(-3px); border-color: #bfd1f4; box-shadow: 0 13px 26px #3051a31c; }
.service-icon { display: grid; place-items: center; flex: none; width: 39px; height: 39px; border-radius: 12px; }
.service-icon svg { width: 22px; height: 22px; }
.tone-blue .service-icon, .overview-topic.tone-blue .topic-mark { color: #315fe6; background: #e6efff; }
.tone-violet .service-icon, .overview-topic.tone-violet .topic-mark { color: #664ad9; background: #edeaff; }
.tone-teal .service-icon, .overview-topic.tone-green .topic-mark { color: #128362; background: #ddf6ed; }
.overview-topic.tone-amber .topic-mark { color: #a56904; background: #fff1d8; }
.service-copy { display: flex; flex-direction: column; align-items: flex-start; gap: 4px; margin-top: 12px; }
.service-copy small { color: #93a1b8; font-size: .54rem; font-weight: 700; letter-spacing: .11em; }
.service-copy strong { color: #1e3152; font-size: .95rem; font-weight: 650; }
.service-copy>span { color: #7e8da7; font-size: .7rem; line-height: 1.65; }
.service-row { display: flex; align-items: center; justify-content: space-between; gap: 8px; width: 100%; margin-top: auto; padding-top: 12px; color: #8998b0; font-size: .67rem; }
.service-meta b { color: #3e5fa6; font-weight: 700; font-variant-numeric: tabular-nums; }
.service-row i { display: grid; place-items: center; width: 24px; height: 24px; border-radius: 50%; background: #fff; color: #5574b9; font-size: .92rem; font-style: normal; box-shadow: 0 3px 9px #355baa15; transition: transform .18s ease, background .18s, color .18s; }
.service-card:hover .service-row i { transform: translateX(2px); background: #3d6df1; color: #fff; }

.refresh-btn { display: grid; place-items: center; flex: none; width: 31px; height: 31px; border: 1px solid #dee8f6; border-radius: 10px; background: #fbfdff; color: #6983b5; }
.refresh-btn:hover:enabled { background: #eef4ff; color: #3763d9; }
.refresh-btn svg { width: 15px; height: 15px; }
.refresh-btn svg.spinning { animation: spin .8s linear infinite; }
@keyframes spin { to { transform: rotate(360deg); } }
.activity-list { display: grid; gap: 3px; margin-top: 10px; }
.activity-item { display: flex; align-items: center; gap: 10px; width: 100%; min-width: 0; padding: 10px 2px; border: 0; border-bottom: 1px solid #eff3f9; background: none; text-align: left; }
.activity-item:last-child { border-bottom: 0; }
.activity-item:hover .activity-copy strong { color: #315fd9; }
.activity-mark { display: grid; place-items: center; flex: none; width: 33px; height: 33px; border-radius: 10px; font: 600 14px var(--serif); }
.activity-mark.question { color: #4469d8; background: #edf3ff; }
.activity-mark.ticket { color: #158262; background: #e8f8f1; }
.activity-copy { display: flex; flex-direction: column; gap: 2px; min-width: 0; flex: 1; }
.activity-copy strong { overflow: hidden; color: #2a3d5f; font-size: .77rem; font-weight: 600; line-height: 1.45; text-overflow: ellipsis; white-space: nowrap; }
.activity-copy span { color: #95a2b8; font-size: .63rem; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.activity-item em { flex: none; padding: 2px 6px; border-radius: 5px; font-size: .6rem; font-style: normal; font-weight: 600; }
.activity-item em.green { color: #1d855a; background: #eaf8f0; }
.activity-item em.amber { color: #916007; background: #fff4df; }
.activity-item em.muted { color: #6c7b91; background: #f0f3f8; }
.recent-empty { display: flex; flex: 1; flex-direction: column; align-items: center; justify-content: center; min-height: 190px; padding: 18px; text-align: center; }
.recent-empty>span { display: grid; place-items: center; width: 42px; height: 42px; border-radius: 13px; background: #eef4ff; color: #6589e1; }
.recent-empty strong { margin-top: 10px; color: #405574; font-size: .82rem; }
.recent-empty p { max-width: 25em; margin: 4px 0 0; color: #94a2b8; font-size: .7rem; line-height: 1.7; }
.recent-loading { display: grid; gap: 9px; margin-top: 20px; }
.recent-loading span:not(.sr) { display: block; height: 40px; border-radius: 10px; background: linear-gradient(90deg, #f2f6fd 20%, #e7eefb 40%, #f2f6fd 60%); background-size: 300% 100%; animation: shimmer 1.3s linear infinite; }
@keyframes shimmer { to { background-position: -300% 0; } }
.topic-panel { margin-top: 22px; padding: 21px 24px 23px; }
.topic-note { color: #9aa8bd; font-size: .67rem; }
.topic-cards { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 11px; margin-top: 15px; }
.overview-topic { display: flex; align-items: center; gap: 10px; min-width: 0; padding: 12px 13px; border: 1px solid #e4ecf7; border-radius: 14px; background: #fcfdff; text-align: left; transition: border-color .16s, box-shadow .16s, transform .16s; }
.overview-topic:hover { border-color: #b8ccf1; background: #fff; transform: translateY(-2px); box-shadow: 0 9px 20px #32549c15; }
.topic-mark { display: grid; place-items: center; flex: none; width: 35px; height: 35px; border-radius: 10px; font: 650 .9rem var(--serif); }
.topic-copy { display: flex; flex-direction: column; min-width: 0; flex: 1; gap: 2px; }
.topic-copy small { color: #8c9bb4; font-size: .62rem; }
.topic-copy strong { color: #2a3d5d; font-size: .77rem; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.topic-go { flex: none; color: #a2b2cb; font-size: .9rem; }
.overview-topic:hover .topic-go { color: #3e6bea; }

@media (max-width: 1240px) {
  .overview-hero { grid-template-columns: minmax(0, 1.6fr) minmax(230px, .7fr); }
  .overview-grid { grid-template-columns: 1fr; }
  .activity-list { grid-template-columns: repeat(2, minmax(0, 1fr)); column-gap: 20px; }
}
@media (max-width: 1000px) {
  .overview-hero { grid-template-columns: 1fr; min-height: 0; }
  .hero-visual { display: none; }
  .service-grid { grid-template-columns: 1fr; }
  .service-card { min-height: 0; display: grid; grid-template-columns: auto minmax(0, 1fr) auto; align-items: center; column-gap: 13px; }
  .service-copy { margin-top: 0; }
  .service-row { width: auto; flex-direction: column-reverse; align-self: stretch; justify-content: flex-end; padding-top: 0; gap: 3px; text-align: right; }
  .service-row i { margin-left: auto; }
  .topic-cards { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 680px) {
  .overview-hero { padding: 25px 20px 24px; border-radius: 22px; }
  .overview-hero h1 { font-size: 2rem; }
  .hero-lead { font-size: .83rem; }
  .hero-ask { flex-wrap: wrap; padding: 8px; gap: 4px; }
  .ask-icon { margin-left: 5px; }
  .hero-ask input { height: 36px; min-width: calc(100% - 50px); font-size: .82rem; }
  .hero-ask button { width: 100%; justify-content: center; }
  .hero-suggestions>span { width: 100%; }
  .overview-grid { gap: 15px; margin-top: 15px; }
  .services-panel, .recent-panel, .topic-panel { padding: 18px 16px; border-radius: 18px; }
  .panel-head h2 { font-size: 1.03rem; }
  .today-label { display: none; }
  .service-card { grid-template-columns: auto minmax(0, 1fr); }
  .service-row { grid-column: 2; flex-direction: row; justify-content: space-between; gap: 8px; margin-top: 2px; }
  .activity-list { grid-template-columns: 1fr; }
  .topic-cards { grid-template-columns: 1fr; gap: 8px; }
  .topic-note { display: none; }
  .float-chip { display: none; }
}
</style>
