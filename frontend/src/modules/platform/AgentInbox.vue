<script setup>
import AgentAssistant from './AgentAssistant.vue'
import AgentKnowledge from './AgentKnowledge.vue'
import { computed, nextTick, reactive, ref, watch } from 'vue'
import { addNote, prioritize, routeTicket, departments as destinations, acceptTicket, getTicket, sendTicketMessage } from '../tickets/module.js'
import { priorities, priorityOrder, statuses, matches, shortId, formatTime } from './agentDesk.js'
const props = defineProps({ visible: Boolean, tickets: Array, departments: Array, templates: Array, loading: Boolean })
const emit = defineEmits(['busy','update','templates','reload'])
const defaults = { department:'', priority:'', status:'', query:'', from:'', to:'' }
const filter = reactive({...defaults})
const invalid = computed(() => filter.from && filter.to && filter.from > filter.to)
const list = computed(() => props.tickets.filter(t => matches(t, filter)).sort(priorityOrder))
const chosen = ref(''), revision = ref(0)
const current = computed(() => list.value.find(t => t.id === chosen.value) || list.value[0])
const detail = ref(null), pending = ref(false), busy = ref(false), error = ref('')
const drafts = reactive({}), history = ref(null), editor = ref(null)
const ticket = computed(() => detail.value?.ticket)
const writable = computed(() => ['处理中','已回复'].includes(ticket.value?.status))
const draft = computed({
  get: () => drafts[ticket.value?.id] || '',
  set: value => { drafts[ticket.value.id] = value }
})
function refresh() { revision.value++ }
function browse(values = {}, id = '') {
  Object.assign(filter, defaults, values)
  chosen.value = id
  refresh()
}
const tab = ref('回复'), note = ref(''), destination = ref(''), reason = ref(''), notice = ref('')
const open = computed(() => ticket.value && !['已关闭','已撤销'].includes(ticket.value.status))
function sync(fresh) {
  const old = ticket.value
  if (!old) return
  const live = fresh.find(t => t.id === old.id)
  if (!live || ['updatedAt','priority','rating','transferAllowed','department','status'].some(k => live[k] !== old[k])) refresh()
}
defineExpose({ browse, refresh, sync })
watch(() => current.value?.id, () => {
  tab.value = '回复'
  note.value = destination.value = reason.value = ''
})
async function manage(kind, priority) {
  if (!open.value || busy.value || props.loading) return
  const id = ticket.value.id
  const moving = kind === '转交'
  if (moving && !confirm('确认转交至' + destination.value + '？学生会看到原因，原部门备注不会转交。')) return
  busy.value = true
  emit('busy', true)
  notice.value = error.value = ''
  let reload = false
  try {
    if (moving) {
      await routeTicket(id, destination.value, reason.value.trim())
      notice.value = '已转交至' + destination.value + '，等待新部门受理。'
      destination.value = reason.value = note.value = ''
      delete drafts[id]
      tab.value = '回复'
      reload = true
    } else if (kind === '备注') {
      await addNote(id, note.value.trim())
      note.value = ''
      notice.value = '已保存部门内部备注。'
    } else {
      await prioritize(id, priority)
      filter.priority = ''
      notice.value = '优先级已调整为' + priority + '。'
      emit('update', {...ticket.value, priority})
    }
    if (!reload) refresh()
  } catch (e) {
    error.value = e.message
    if (e.status === 403 || e.status === 409) detail.value = null
  } finally {
    busy.value = false
    emit('busy', false)
    if (reload) emit('reload')
  }
}
function bottom() {
  nextTick(() => { if (history.value) history.value.scrollTop = history.value.scrollHeight })
}
// 只展示最后一次选中的工单，忽略快速切换时迟到的响应。
watch([() => props.visible && current.value?.id, revision], async ([id], _, onCleanup) => {
  let stale = false
  onCleanup(() => { stale = true })
  detail.value = null
  error.value = ''
  pending.value = !!id
  if (!id) return
  try {
    const result = await getTicket(id)
    if (stale) return
    chosen.value = id
    detail.value = result
    bottom()
  } catch (e) {
    if (!stale) error.value = e.message
  } finally { if (!stale) pending.value = false }
})
async function submit(accepting) {
  if (busy.value || props.loading || !ticket.value) return
  const id = ticket.value.id, body = draft.value.trim()
  if (!accepting && (!writable.value || !body || body.length > 1000)) return
  busy.value = true
  emit('busy', true)
  error.value = ''
  let saved = false
  try {
    if (accepting) await acceptTicket(id)
    else {
      await sendTicketMessage(id, body)
      delete drafts[id]
    }
    saved = true
    const result = await getTicket(id)
    // 受理后保留当前对话，避免待受理筛选自动切到下一位学生。
    if (!matches(result.ticket, filter)) Object.assign(filter, defaults)
    chosen.value = id
    detail.value = result
    emit('update', result.ticket)
    bottom()
  } catch (e) {
    if (saved || e.status === 403 || e.status === 409) detail.value = null
    error.value = saved ? '操作已成功，读取最新记录失败，请刷新。' : e.message
  } finally {
    busy.value = false
    emit('busy', false)
  }
}
function insert(body, replace = false) {
  if (!writable.value || busy.value || props.loading) return
  const next = replace ? body : [draft.value, body].filter(Boolean).join('\n')
  if (next.length > 1000) { error.value = '插入后会超过 1000 字，请先精简草稿。'; return }
  error.value = ''
  draft.value = next
  editor.value.focus()
}
</script>
<template>
  <div>
    <fieldset class="surface filters" :disabled="busy" aria-label="咨询单筛选">
      <input type="search" v-model="filter.query" placeholder="搜索单号、问题或最近消息" aria-label="搜索咨询单">
      <select v-model="filter.department" aria-label="承接部门"><option value="">全部授权部门</option><option v-for="d in departments" :key="d">{{ d }}</option></select>
      <select v-model="filter.status" aria-label="咨询状态"><option value="">全部状态</option><option v-for="s in statuses" :key="s">{{ s }}</option></select>
      <select v-model="filter.priority" aria-label="优先级筛选"><option value="">全部优先级</option><option v-for="p in priorities" :key="p">{{ p }}</option></select>
      <label>提交时间<input type="date" v-model="filter.from" aria-label="开始日期">至<input type="date" v-model="filter.to" aria-label="结束日期"></label>
      <button class="link" @click="browse()">重置</button>
    </fieldset>
    <p class="notice" v-if="notice" role="status">{{ notice }} <button class="link" @click="notice=''">知道了</button></p>
    <div v-if="!list.length" class="surface empty">
      <strong>{{ invalid ? '开始日期不能晚于结束日期' : !departments.length ? '请联系管理员分配承接部门' : tickets.length ? '没有符合条件的咨询单' : '授权部门还没有咨询单' }}</strong>
      <button v-if="tickets.length || invalid" class="link" @click="browse()">清除筛选</button>
      <p v-else>学生提交咨询后，会按承接部门出现在这里。</p>
    </div>
    <div v-else class="columns">
      <section class="surface queue">
        <header><h2>咨询单</h2><small>{{ list.length }} 条</small></header>
        <div class="scroll">
          <button v-for="t in list" :key="t.id" :class="{selected:current.id===t.id}" :aria-pressed="current.id===t.id" :disabled="busy" @click="chosen=t.id">
            <span><em :class="{waiting:t.status==='待受理'}">{{ t.status }}</em><small>{{ formatTime(t.updatedAt || t.createdAt) }}</small></span>
            <b><span class="rank" :class="{urgent:t.priority==='紧急', high:t.priority==='较高'}">{{ t.priority || '普通' }}</span>{{ t.text }}</b><small>{{ t.department }} · {{ shortId(t.id) }}</small>
          </button>
        </div>
      </section>
      <section class="surface chat">
        <p v-if="pending" class="empty">正在读取对话…</p>
        <p v-if="error" class="alert" role="alert">{{ error }} <button class="link" @click="refresh">重新读取</button></p>
        <template v-if="ticket">
          <header><h2>{{ ticket.department }} · {{ shortId(ticket.id) }}</h2><em>{{ ticket.status }}</em></header>
          <div class="history" ref="history" aria-live="polite">
            <article><small>学生提交 · {{ formatTime(ticket.createdAt) }}</small><p>{{ ticket.text }}</p></article>
            <article v-for="m in detail.messages" :key="m.id" :class="{mine:m.authorKind==='AGENT'}">
              <small>{{ m.authorKind==='SYSTEM' ? '部门转交' : m.authorKind==='AGENT' ? m.authorName || '客服' : '学生' }} · {{ formatTime(m.createdAt) }}</small><p>{{ m.body }}</p>
            </article>
          </div>
          <footer v-if="ticket.status==='待受理'"><small>受理后即可回复学生</small><button class="primary" :disabled="busy || loading" @click="submit(true)">受理咨询单</button></footer>
          <form v-else-if="writable" @submit.prevent="submit(false)">
            <textarea aria-label="回复学生" ref="editor" v-model="draft" rows="3" maxlength="1000" :disabled="busy || loading" placeholder="输入回复，或从快捷回复中插入话术…"></textarea>
            <footer><small>{{ draft.length }} / 1000</small><button class="primary" :disabled="busy || loading || !draft.trim()">发送回复</button></footer>
          </form>
          <small v-else>咨询单{{ ticket.status }}，当前仅可查看对话。</small>
        </template>
      </section>
      <aside class="surface tools">
        <h2>咨询单信息</h2>
        <p>{{ current.department }}<br><small>提交于 {{ formatTime(current.createdAt) }} · {{ ticket?.messageCount ?? current.messageCount }} 条消息</small><br v-if="current.rating"><strong v-if="current.rating">学生评价 · {{ current.rating }} 星</strong></p>
        <label class="level" v-if="open">优先级<select :value="ticket.priority || '普通'" :disabled="busy || loading" @change="manage('优先级',$event.target.value)"><option v-for="p in priorities" :key="p">{{ p }}</option></select></label>
        <div class="tabs"><button v-for="name in ['回复','AI 辅助','知识入库','备注','转交']" :key="name" :disabled="busy" :aria-pressed="tab===name" @click="tab=name">{{ name }}{{ name==='备注' && detail?.notes?.length ? ' '+detail.notes.length : '' }}</button></div>
        <template v-if="tab==='AI 辅助'">
          <AgentAssistant v-if="ticket" :key="ticket.id + ticket.updatedAt" :ticket="ticket" :writable="writable && !busy && !loading" :draft="draft" @insert="insert" />
        </template>
        <AgentKnowledge v-else-if="tab==='知识入库'" :key="(ticket?.id || '') + ':' + (ticket?.updatedAt || '')" :ticket="ticket" :messages="detail?.messages || []" :disabled="busy || loading" />
        <div v-else-if="tab==='备注'" class="ops">
          <small>仅当前承接部门客服可见，不会发送给学生。</small>
          <form v-if="open" @submit.prevent="manage('备注')">
            <textarea v-model="note" :disabled="busy" rows="3" maxlength="1000" placeholder="填写部门内部备注" required></textarea>
            <button class="primary" :disabled="busy || loading || !note.trim()">保存备注</button>
          </form>
          <article v-for="n in detail?.notes" :key="n.id"><small>{{ n.author }} · {{ formatTime(n.createdAt) }}</small><p>{{ n.body }}</p></article>
        </div>
        <div v-else-if="tab==='转交'" class="ops">
          <form v-if="open && ticket.transferAllowed" @submit.prevent="manage('转交')">
            <small>新部门可查看咨询和对话，学生会收到转交记录。内部备注不随单转交。</small>
            <select aria-label="转交至" v-model="destination" :disabled="busy" required><option value="">选择承接部门</option><option v-for="d in destinations.filter(d=>d!==current.department)" :key="d">{{ d }}</option></select>
            <textarea v-model="reason" :disabled="busy" rows="3" maxlength="300" required placeholder="填写转交原因（学生可见）"></textarea>
            <button class="primary" :disabled="busy || loading || !destination || !reason.trim()">转交咨询单</button>
          </form>
          <small v-else-if="open">学生尚未授权。请先说明转交原因，请学生在咨询单中点击「允许转交一次」。</small>
          <small v-else>当前状态不可转交。</small>
        </div>
        <template v-else>
        <header><h2>快捷回复</h2><button class="link" :disabled="busy" @click="$emit('templates')">管理</button></header>
        <small>{{ writable ? '点击插入草稿，确认后发送。' : '可回复时即可插入话术。' }}</small>
        <div class="scroll">
          <button v-for="(item,i) in templates" :key="i" :title="item.body" :disabled="!writable || busy || loading" @click="insert(item.body)"><b>{{ item.title }}</b><small>{{ item.body }}</small></button>
        </div>
        </template>
      </aside>
    </div>
  </div>
</template>
<style scoped>
.level,.tabs,.notice{display:flex;align-items:center;justify-content:space-between;gap:6px;margin-bottom:12px;font-size:.86rem}
.notice{padding:10px 16px;background:#e6f1ff;color:#2758ae;border-radius:10px}
.tabs{flex-wrap:wrap}
.tabs button{flex:1 1 auto;white-space:nowrap;font-size:.75rem;border:0;border-radius:7px;padding:6px 5px;background:#f2f6fe;color:#496189}
.tabs button[aria-pressed=true]{background:#3b6ef5;color:white}
.scroll .rank{display:inline;color:#677798;margin-right:6px;font-size:.75rem}
.scroll .urgent{color:#c43529}.scroll .high{color:#a35d06}
.ops{overflow:auto;min-height:0}.ops select,.ops textarea{margin-top:10px;width:100%}
.ops article{margin-top:12px}.ops article p{max-width:100%;padding:8px}
.columns .tools>p{margin:6px 0 10px;padding-bottom:8px}

.filters,.filters label,footer,.scroll span{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.filters{margin:0 0 16px;padding:14px!important}
.filters label{font-size:.8rem;color:var(--muted)}
.filters input[type=search]{flex:1;min-width:min(210px,100%)}
.filters input[type=date]{padding-inline:6px}
.columns{display:grid;grid-template-columns:minmax(220px,1fr) minmax(320px,2fr) minmax(240px,1.18fr);gap:14px}
.columns .surface{padding:16px;display:flex;flex-direction:column;height:clamp(580px,69vh,850px)}
.scroll,.history{overflow:auto;flex:1;min-height:0;scrollbar-width:thin}
.scroll button{display:block;width:100%;border:1px solid transparent;border-bottom-color:var(--line);background:white;text-align:left;color:var(--ink);padding:12px 8px;font-size:.88rem}
.scroll button:hover:enabled,.scroll .selected{background:#f0f5ff;border-color:#c1d5ff;border-radius:10px}
.scroll b,.tools .scroll small{display:-webkit-box;overflow:hidden;-webkit-line-clamp:2;-webkit-box-orient:vertical;margin:5px 0}
.scroll span,footer{justify-content:space-between;gap:4px}
em{color:#315fc6;border-radius:6px;background:#e8f0ff;padding:3px 7px;font-weight:600;font-style:normal;font-size:.76rem;white-space:nowrap}
em.waiting{color:#98520a;background:#fff3dd}
.history{border-block:1px solid var(--line);padding:16px 0;margin-bottom:14px}
article{margin-bottom:16px}
article p{white-space:pre-wrap;width:fit-content;max-width:88%;padding:10px 14px;background:#f2f5fb;border-radius:3px 14px 14px;margin-top:4px;font-size:.92rem;text-align:left}
.mine{text-align:right}
.mine p{margin-left:auto;color:white;background:#3868e5;border-radius:14px 3px 14px 14px}
textarea{width:100%;max-height:180px;display:block;margin-bottom:9px}
.primary{padding:8px 16px;font-size:.88rem}
.tools p{font-size:.9rem;margin:10px 0 20px;border-bottom:1px solid var(--line);padding-bottom:16px}
.tools button:disabled{opacity:.83}
@media(max-width:1080px){.columns{grid-template-columns:minmax(195px,1fr) minmax(0,2fr)}.columns .tools{grid-column:1/-1;height:auto}.tools .ops{max-height:360px}.tools .scroll{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));max-height:260px;flex:auto}}
@media(max-width:820px){.columns{grid-template-columns:100%}.columns .queue{height:auto}.queue .scroll{max-height:200px;flex:auto}.filters label{gap:5px}.filters input[type=date]{max-width:135px}.tools .scroll{grid-template-columns:100%}}
</style>
