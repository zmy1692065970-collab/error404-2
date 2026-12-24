<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { listDepartmentTickets } from '../tickets/module.js'
import AgentStats from './AgentStats.vue'
import AgentOverview from './AgentOverview.vue'
import AgentInbox from './AgentInbox.vue'
import QuickReplies from './QuickReplies.vue'
import { phrases, reminders, formatTime } from './agentDesk.js'

const props = defineProps({ identity: Object })
const emit = defineEmits(['logout'])
const pages = [
  { name: '工作台', title: '客服工作台', hint: '查看授权部门的咨询动态与待办事项。', icon: 'M3 3h7v7H3z M14 3h7v7h-7z M3 14h7v7H3z M14 14h7v7h-7z' },
  { name: '咨询单', title: '部门咨询单', hint: '查看并回复授权部门内学生提交的咨询单。', icon: 'M2 5h20v14H2z M2 6l10 7 10-7' },
  { name: '快捷回复', title: '快捷回复', hint: '自定义话术仅保存在当前浏览器，按客服账号区分。', icon: 'M3 4h18v14H9l-6 4z M7 9h10M7 13h6' },
  { name: '消息提醒', title: '消息提醒', hint: '每 30 秒检查待受理咨询和学生追问，等待满 30 分钟标记超时。', icon: 'M4 17h16l-2-4V9a6 6 0 0 0-12 0v4z M10 20q2 3 4 0' },
  { name: '服务分析', title: '服务分析', hint: '按提交日期统计授权部门的咨询量、响应效率和学生评价。', icon: 'M3 3v18h18 M8 16v-5 M13 16V5 M18 16V8' }
]
const page = ref(0), inbox = ref(null), tickets = ref([]), now = ref(Date.now())
const loading = ref(false), error = ref(''), busy = ref(false)
const departments = computed(() => props.identity.departments || [])
const storageKey = 'campus-desk:replies:' + (props.identity.id || props.identity.username)
const custom = ref([]), storageError = ref('')
try {
  const items = JSON.parse(localStorage.getItem(storageKey) || '[]')
  custom.value = items.filter(t => typeof t?.title === 'string' && typeof t.body === 'string')
} catch { storageError.value = '无法读取本地话术，请检查浏览器存储设置。' }
function save(items, done) {
  try {
    localStorage.setItem(storageKey, JSON.stringify(items))
    custom.value = items
    storageError.value = ''
    done()
  } catch { storageError.value = '保存失败，请检查浏览器存储空间和权限。' }
}
const alerts = computed(() => reminders(tickets.value, now.value))
const rated = computed(() => tickets.value.filter(t => t.rating))
const average = computed(() => rated.value.length ? (rated.value.reduce((n,t) => n + t.rating, 0) / rated.value.length).toFixed(1) : '暂无')
let timer, polling = false
async function poll() {
  if (document.hidden || busy.value || loading.value || polling || error.value) return
  polling = true
  const previous = tickets.value
  try {
    const fresh = await listDepartmentTickets()
    if (busy.value || loading.value || previous !== tickets.value) return
    now.value = Date.now()
    tickets.value = fresh
    if (page.value === 1) inbox.value.sync(fresh)
  } catch (e) {
    if (e.status === 403) tickets.value = []
    error.value = e.message
  } finally { polling = false }
}
async function refresh() {
  if (loading.value || busy.value) return
  loading.value = true
  error.value = ''
  try {
    tickets.value = await listDepartmentTickets()
    now.value = Date.now()
    if (page.value === 1) inbox.value.refresh()
  } catch (e) {
    tickets.value = []
    error.value = e.message || '读取失败，请重试。'
  } finally { loading.value = false }
}
function browse(filter, id) {
  inbox.value.browse(filter, id)
  page.value = 1
}
function update(ticket) {
  tickets.value = [ticket, ...tickets.value.filter(t => t.id !== ticket.id)]
  now.value = Date.now()
}
onMounted(() => {
  if (props.identity.role !== 'AGENT') return
  refresh()
  timer = setInterval(poll, 30000)
})
onUnmounted(() => clearInterval(timer))
</script>
<template>
  <div v-if="identity.role === 'AGENT'" class="workspace">
    <aside class="rail">
      <div class="brand"><span class="mark" aria-hidden="true"><i></i><i></i><i></i></span>人工客服</div>
      <nav aria-label="人工客服导航">
        <button v-for="(item,i) in pages" :key="item.name" :aria-current="page === i ? 'page' : undefined" :disabled="busy" @click="page=i">
          <svg viewBox="0 0 24 24" aria-hidden="true"><path :d="item.icon"/></svg>{{ item.name }}<b v-if="i === 3 && alerts.length" class="badge">{{ alerts.length }}</b>
        </button>
      </nav>
      <div class="agent-ident"><small>当前身份</small><p>{{ identity.name }} · 人工客服</p><small>仅能查看并处理授权部门的学生咨询单。</small></div>
      <div class="account"><span class="avatar">{{ (identity.name || identity.username).slice(0,1) }}</span><div><small>人工客服</small><strong>{{ identity.username }}</strong></div><button @click="emit('logout')">退出</button></div>
    </aside>
    <main class="desk" :class="{wide: page === 1}">
      <div class="breadcrumb">人工客服 <span>/</span> {{ pages[page].name }}</div>
      <div class="intro">
        <div><h1>{{ pages[page].title }}</h1><p>{{ pages[page].hint }}</p></div>
        <button v-if="page !== 2" class="outline" :disabled="loading || busy" @click="refresh">{{ loading ? '读取中…' : '刷新' }}</button>
      </div>
      <p v-if="storageError" role="alert" class="alert">{{ storageError }}</p>
      <p v-if="page !== 2 && error" class="alert" role="alert">{{ error }}</p>
      <div class="surface summary" v-if="page === 0 && !error">
        <button class="link" @click="page=3">待跟进 {{ alerts.length }} 单 · 超时 {{ alerts.filter(t=>t.overdue).length }} 单 →</button>
        <small>平均评价 {{ average }}{{ rated.length ? ' 星' : '' }} · {{ rated.length }} 条评价</small>
      </div>
      <section class="surface" v-if="page === 3 && !error">
        <header><h2>待跟进 · {{ alerts.length }}</h2><small>按优先级和等待时间排列</small></header>
        <p class="empty" v-if="!alerts.length">暂无待跟进的咨询</p>
        <button class="reminder" v-for="t in alerts" :key="t.id" @click="browse({}, t.id)">
          <b>{{ t.label }} · {{ t.priority }}</b><span>{{ t.department }} · {{ t.text }}</span>
          <small :class="{late:t.overdue}">{{ t.overdue ? '已超时' : '等待中' }} · {{ t.minutes }} 分钟 · {{ formatTime(t.updatedAt || t.createdAt) }}</small>
        </button>
      </section>
      <AgentStats v-if="page === 4 && !error" :tickets="tickets" :now="now" :departments="departments" @browse="browse" />
      <AgentOverview v-if="page === 0 && !error && !loading" :tickets="tickets" :now="now" :departments="departments" @browse="browse" @templates="page=2" />
      <AgentInbox v-show="page === 1 && !error" ref="inbox" :visible="page === 1 && !error" :tickets="tickets" :departments="departments" :templates="[...custom,...phrases]" :loading="loading" @busy="busy=$event" @update="update" @reload="refresh" @templates="page=2" />
      <QuickReplies v-show="page === 2" :custom="custom" @save="save" />
    </main>
  </div>
  <div v-else class="loading">当前账号没有客服权限。 <button class="link" @click="emit('logout')">退出</button></div>
</template>
<style scoped>
.badge{background:#e55353;color:white;padding:0 6px;border-radius:20px;font-size:.72rem;margin-left:auto}
.desk .summary,.reminder{display:flex;align-items:center;justify-content:space-between;gap:10px;flex-wrap:wrap;padding:12px 18px;margin-bottom:14px}
.reminder{width:100%;border:0;border-top:1px solid var(--line);background:white;color:var(--ink);text-align:left;font-size:.9rem}
.reminder span{flex:1;min-width:130px;overflow-wrap:anywhere}
.reminder:hover{background:#f3f7ff}
.desk .reminder .late{color:#bc4134}
@media(max-width:680px){.rail nav{display:grid;grid-template-columns:repeat(3,1fr)}.rail nav button{border-radius:8px}}
.rail{overflow:auto}
.agent-ident{margin-top:auto;padding-top:18px;border-top:1px solid var(--line);font-size:.9rem}
.agent-ident p{margin:6px 0}
.intro{display:flex;justify-content:space-between;align-items:center;gap:10px;margin-top:30px}
.intro h1{font-size:clamp(2rem,3vw,3rem)}
.intro p{font-size:.94rem;margin-top:7px}
.wide{max-width:1680px;padding-inline:clamp(16px,2.6vw,42px)}
.wide .intro{margin:18px 0;padding-top:10px}
.wide h1{font-size:1.95rem}
.desk :deep(.surface){padding:clamp(16px,1.6vw,26px);background:white;border:1px solid var(--line);border-radius:16px;box-shadow:0 8px 24px #2b4a7a0d;min-width:0;overflow-wrap:anywhere}
.workspace :deep(svg){width:19px;fill:none;stroke:currentColor;stroke-width:1.8;stroke-linejoin:round;stroke-linecap:round}
.desk :deep(.metric svg){width:42px}
.desk :deep(h2){font-size:1.04rem;color:#16233f}
.desk :deep(header){display:flex;align-items:center;justify-content:space-between;gap:8px;margin-bottom:12px}
.workspace :deep(small){font-size:.78rem;color:var(--muted)}
.desk :deep(.link){font-size:.84rem}
.desk :deep(.outline),.desk :deep(input),.desk :deep(select),.desk :deep(textarea){border:1px solid #d7e3f8;border-radius:9px;background:white;padding:8px 12px;min-width:0;color:var(--ink);font-size:.88rem;resize:vertical}
.desk :deep(.outline){color:var(--accent);white-space:nowrap;font-weight:600;padding-inline:17px}
.desk :deep(.outline:hover){background:#edf3ff}
.desk :deep(.empty){padding:32px 0;text-align:center;color:var(--muted);font-size:.86rem}
.desk :deep(.empty strong){display:block;color:var(--ink);margin-bottom:5px}
@media(max-width:680px){.agent-ident,.wide .intro p{display:none}.rail nav button{white-space:nowrap;font-size:.8rem}.intro p{font-size:.82rem}.rail svg{max-width:15px}.desk :deep(.metric svg){width:30px}}
</style>
