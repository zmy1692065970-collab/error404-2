<script setup>
import { computed, nextTick, ref, watch } from 'vue'

import { askQuestion, askQuestionStream, endConversation as endConversationRequest, readHistory, saveFeedback } from './module.js'
import AnswerCard from './AnswerCard.vue'

const props = defineProps({ page: String })
const emit = defineEmits(['transfer', 'navigate', 'busy'])
const draft = ref(''), turns = ref([]), history = ref([])
const busy = ref(false), error = ref(''), notice = ref('')
const historyQuery = ref(''), historyFilter = ref('ALL'), threadRef = ref(null)
const promptChips = ['校园卡丢了怎么办？', '怎么申请在读证明？']
const quickQuestions = [
  { name: '校园卡', desc: '丢失、挂失与补办', question: '校园卡丢了怎么办？', mark: '卡', tone: 'blue' },
  { name: '教务', desc: '在读证明与学籍事务', question: '怎么申请在读证明？', mark: '教', tone: 'violet' },
  { name: '后勤', desc: '宿舍设施与日常报修', question: '宿舍设施坏了怎么报修？', mark: '修', tone: 'green' },
  { name: '学生事务', desc: '学生证遗失与补办', question: '学生证丢了怎么补办？', mark: '证', tone: 'amber' },
  { name: '校园卡', desc: '补办地点与校区指引', question: '校园卡去哪里补办？', mark: '补', tone: 'sky' }
]

function hasAnswer(item) {
  return item.kind === 'ANSWERED' || (item.turns || []).some(turn => turn.kind === 'ANSWERED')
}
function isConversationActive(item) {
  return item.conversationStatus === 'ACTIVE'
    && (!item.conversationExpiresAt || new Date(item.conversationExpiresAt).getTime() > Date.now())
}
function historyText(item) {
  const parts = [item.text, item.answer, item.contextQuestion, item.evidence?.title, item.evidence?.version,
    item.evidence?.scope, item.feedbackDetail]
  for (const turn of item.turns || []) {
    parts.push(turn.text, turn.answer, turn.contextQuestion, turn.evidence?.title, turn.evidence?.version,
      turn.evidence?.scope, turn.feedbackDetail)
  }
  return parts.filter(Boolean).join(' ').toLowerCase()
}
const historyTabs = computed(() => [
  { value: 'ALL', label: '全部', count: history.value.length },
  { value: 'ANSWERED', label: '已回答', count: history.value.filter(hasAnswer).length },
  { value: 'FOLLOWUP', label: '待补充 / 转人工', count: history.value.filter(item => !hasAnswer(item)).length }
])
const answeredCount = computed(() => history.value.filter(hasAnswer).length)
const feedbackCount = computed(() => history.value.filter(item => item.feedback).length)
const filteredHistory = computed(() => {
  const keyword = historyQuery.value.trim().toLowerCase()
  return history.value.filter(item => {
    if (historyFilter.value === 'ANSWERED' && !hasAnswer(item)) return false
    if (historyFilter.value === 'FOLLOWUP' && hasAnswer(item)) return false
    if (!keyword) return true
    return historyText(item).includes(keyword)
  })
})
const historySummary = computed(() => historyQuery.value.trim() || historyFilter.value !== 'ALL'
  ? `找到 ${filteredHistory.value.length} 条符合条件的记录`
  : `共 ${history.value.length} 条问答记录`)

async function run(action, failure) {
  if (busy.value) return
  busy.value = true
  emit('busy', true)
  error.value = ''
  try {
    await action()
  } catch {
    error.value = failure
  } finally {
    busy.value = false
    emit('busy', false)
  }
}
function loadHistory() {
  notice.value = ''
  return run(async () => { history.value = await readHistory() }, '未能读取问答记录，请重试。')
}
watch(() => props.page, page => {
  error.value = ''; notice.value = ''
  if (page === '问答记录') loadHistory()
})
function clearHistoryFilters() {
  historyQuery.value = ''
  historyFilter.value = 'ALL'
}
function applyConversation(root, answer) {
  if (answer.conversationId != null) root.conversationId = answer.conversationId
  if (answer.conversationStatus) root.conversationStatus = answer.conversationStatus
  if (answer.conversationExpiresAt) root.conversationExpiresAt = answer.conversationExpiresAt
  root.conversationEndedAt = answer.conversationEndedAt || null
  root.conversationEndReason = answer.conversationEndReason || null
}
function markConversationClosed(root, message) {
  root.conversationStatus = 'ENDED'
  root.conversationEndedAt = root.conversationEndedAt || new Date().toISOString()
  root.conversationEndReason = root.conversationEndReason || 'EXPIRED'
  error.value = message || '对话已结束，请重新提问。'
}
function findRoot(id) {
  return turns.value.find(item => item.id === id) || history.value.find(item => item.id === id) || null
}
function findQuestion(id) {
  for (const root of [...turns.value, ...history.value]) {
    if (root.id === id) return root
    const nested = (root.turns || []).find(turn => turn.id === id)
    if (nested) return nested
  }
  return null
}
function ask(text) {
  const question = String(text || '').trim()
  if (!question || busy.value) return
  return run(async () => {
    const turn = { id: 'stream-' + Date.now(), text: question, answer: '', kind: 'ANSWERED', answeredAt: new Date().toISOString(), streaming: true, contextQuestion: null, evidence: null, choices: [], conversationId: null, conversationStatus: null, conversationExpiresAt: null, conversationEndedAt: null, conversationEndReason: null, turns: [] }
    turns.value.unshift(turn)
    notice.value = ''
    nextTick(() => threadRef.value?.scrollIntoView({ behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth', block: 'nearest' }))
    let completed = false
    try {
      let received = false
      let answer = null
      try {
        answer = await askQuestionStream(question, null, { onToken: piece => { received = true; turn.answer += piece } })
      } catch (streamFailure) {
        // 已开始输出内容时说明答复可能只剩一半，不能悄悄重发再换一份答案；直接提示核对。
        if (received) throw streamFailure
        answer = await askQuestion(question, null)
      }
      const index = turns.value.findIndex(item => item.id === turn.id)
      if (index >= 0) turns.value.splice(index, 1, { ...answer, turns: answer.turns || [] })
      completed = true
      draft.value = ''
    } finally {
      if (!completed) {
        const index = turns.value.findIndex(item => item.id === turn.id)
        if (index >= 0) turns.value.splice(index, 1)
      }
    }
  }, '未能确认问答已保存，请到问答记录核对，或稍后重试。')
}
/** 卡片内追问/补充信息：挂在原会话上，不新建卡片；成功后顺延 30 分钟有效期。 */
function followUp(root, text) {
  const question = String(text || '').trim()
  if (!question || busy.value) return
  const conversationId = root.conversationId ?? root.id
  if (!isConversationActive(root)) {
    root.conversationStatus = 'ENDED'
    error.value = '对话已结束，请在页面上方重新提问。'
    return
  }
  return run(async () => {
    const turn = { id: 'stream-' + Date.now() + '-' + Math.random().toString(36).slice(2, 7), text: question, answer: '', kind: 'ANSWERED', answeredAt: new Date().toISOString(), streaming: true, contextQuestion: null, evidence: null, choices: [] }
    if (!Array.isArray(root.turns)) root.turns = []
    root.turns.push(turn)
    notice.value = ''
    let saved = false
    try {
      let received = false
      let answer = null
      try {
        answer = await askQuestionStream(question, conversationId, { onToken: piece => { received = true; turn.answer += piece } })
      } catch (streamFailure) {
        if (received) throw streamFailure
        if (streamFailure?.status === 409) {
          markConversationClosed(root, streamFailure.message)
          return
        }
        try {
          answer = await askQuestion(question, conversationId)
        } catch (fallbackFailure) {
          if (fallbackFailure?.status === 409) {
            markConversationClosed(root, fallbackFailure.message)
            return
          }
          throw fallbackFailure
        }
      }
      const index = root.turns.findIndex(item => item.id === turn.id)
      if (index >= 0) {
        root.turns.splice(index, 1, { ...answer, conversationId: answer.conversationId ?? conversationId, replyTo: answer.replyTo ?? conversationId, turns: answer.turns || [] })
      }
      applyConversation(root, answer)
      saved = true
      notice.value = '追问已保存。'
    } finally {
      if (!saved) {
        const index = root.turns.findIndex(item => item.id === turn.id)
        if (index >= 0) root.turns.splice(index, 1)
      }
    }
  }, '未能确认追问已保存，请到问答记录核对，或稍后重试。')
}
function choose(choice, id) {
  const root = findRoot(id)
  if (root) return followUp(root, choice)
}
function followup(text, root) {
  return followUp(root, text)
}
function endConversation(root) {
  if (busy.value) return
  const conversationId = root.conversationId ?? root.id
  return run(async () => {
    const result = await endConversationRequest(conversationId)
    root.conversationStatus = result.status
    root.conversationExpiresAt = result.expiresAt
    root.conversationEndedAt = result.endedAt
    root.conversationEndReason = result.endReason
    notice.value = '对话已结束，如需继续咨询请在上方重新提问。'
  }, '未能结束对话，请重试。')
}
function vote(item, value) {
  return run(async () => {
    await saveFeedback(item.id, value)
    const target = findQuestion(item.id)
    if (target) target.feedback = value
    notice.value = '反馈已保存，谢谢你的认真评价。'
  }, '未能保存反馈，请重试。')
}
function saveDetail(item, detail) {
  return run(async () => {
    await saveFeedback(item.id, item.feedback, detail)
    const target = findQuestion(item.id)
    if (target) target.feedbackDetail = detail || null
    notice.value = '补充说明已保存。'
  }, '未能保存补充说明，请重试。')
}

defineExpose({ askExternal: ask })
</script>

<template>
  <div v-if="page === '在线问答'" class="chat-page">
    <section class="chat-hero">
      <div class="chat-hero-copy">
        <p class="chat-eyebrow"><span aria-hidden="true">✦</span>校园事务 · 智能问答</p>
        <h1>今天想咨询什么？</h1>
        <p class="chat-lead">从挂失校园卡到申请在读证明，先查已审核发布的办事资料。每个回答都标清来源、版本与适用范围，办事更有底。</p>
        <div class="trust-list" aria-label="服务特点">
          <span><i aria-hidden="true">✓</i>来源可追溯</span>
          <span><i aria-hidden="true">✓</i>答复可反馈</span>
          <span><i aria-hidden="true">✓</i>未解决可转人工</span>
        </div>
      </div>
      <div class="chat-hero-art" aria-hidden="true">
        <span class="hero-ring ring-one"></span><span class="hero-ring ring-two"></span>
        <div class="answer-orb"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.55" stroke-linecap="round" stroke-linejoin="round"><path d="M20.5 11.5a8.2 8.2 0 0 1-8.4 8.1H4l-1.8.9 1.2-3.7A8.2 8.3 0 1 1 20.5 11.5Z"/><path d="M8 11.5h.01M12 11.5h.01M16 11.5h.01"/></svg></div>
        <span class="hero-float float-book"><i></i>资料依据</span>
        <span class="hero-float float-spark">✦</span>
      </div>
    </section>

    <p v-if="error" role="alert" class="chat-alert"><span aria-hidden="true">!</span>{{ error }}</p>
    <p v-if="notice" role="status" class="chat-toast"><span aria-hidden="true">✓</span>{{ notice }}</p>

    <div class="chat-shell">
      <div class="chat-primary">
        <form class="ask-composer" @submit.prevent="ask(draft)">
          <header class="ask-head">
            <div><label class="ask-label" for="question">向服务台提问</label><p>把你知道的情况写下来，问题越具体，越容易找到对应指引。</p></div>
            <span class="ask-ready" :class="{ working: busy }"><i></i>{{ busy ? '正在查找答案' : '知识服务就绪' }}</span>
          </header>
          <div class="ask-input-wrap">
            <textarea id="question" v-model="draft" :disabled="busy" maxlength="500" placeholder="例如：我的饭卡不见了，该怎么办？" @keydown.ctrl.enter.prevent="ask(draft)"></textarea>
            <span class="ask-count">{{ draft.length }} / 500</span>
          </div>
          <div class="ask-suggestions" aria-label="问题示例">
            <span>试试这样问</span>
            <button v-for="suggestion in promptChips" :key="suggestion" type="button" :disabled="busy" @click="draft = suggestion">{{ suggestion }}</button>
          </div>
          <footer class="ask-actions">
            <small><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 3 5 6v5c0 4.6 2.9 8.1 7 10 4.1-1.9 7-5.4 7-10V6l-7-3Z"/><path d="m9 12 2.1 2.1L15.2 10"/></svg>基于已审核资料与教学示例作答</small>
            <span class="ask-shortcut"><kbd>Ctrl</kbd><i>+</i><kbd>Enter</kbd><span>发送</span></span>
            <button type="submit" class="ask-send" :disabled="busy || !draft.trim()"><span>{{ busy ? '正在查找…' : '发送问题' }}</span><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M4 12h15M13 6l6 6-6 6"/></svg></button>
          </footer>
        </form>

        <div ref="threadRef" class="answer-stream" aria-live="polite" aria-label="问答结果">
          <div v-if="!turns.length" class="chat-welcome">
            <span class="welcome-mark" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.55" stroke-linecap="round" stroke-linejoin="round"><path d="M12 6.5C10.2 5 7.8 4.3 3.5 4.5v13c4.3-.2 6.7.5 8.5 2 1.8-1.5 4.2-2.2 8.5-2v-13c-4.3-.2-6.7.5-8.5 2Z"/><path d="M12 6.5v13M6.5 8.5h2.8M6.5 12h2.8M14.8 8.5h2.8M14.8 12h2.8"/></svg></span>
            <div class="welcome-copy"><h2>从一个问题开始</h2><p>没有头绪也没关系，可以先选择右侧的常见办事问题。回答下方可以评价是否有帮助，也可以展开补充说明。</p></div>
            <div class="welcome-flow" aria-label="问答流程"><span><b>1</b>描述问题</span><i>→</i><span><b>2</b>查看资料依据</span><i>→</i><span><b>3</b>反馈或转人工</span></div>
          </div>
          <AnswerCard v-for="item in turns" :key="item.id" :item="item" :busy="busy" @choose="choose" @followup="followup" @end="endConversation" @vote="vote" @detail="saveDetail" @transfer="emit('transfer', $event)" />
        </div>
      </div>

      <aside class="guide-panel" aria-labelledby="quick-guide-title">
        <header class="guide-head"><div><p>快捷入口</p><h2 id="quick-guide-title">常见办事问题</h2></div><span>{{ quickQuestions.length }} 个</span></header>
        <p class="guide-desc">选择一个办事主题，直接查看对应指引。</p>
        <div class="guide-list">
          <button v-for="topic in quickQuestions" :key="topic.question" type="button" class="guide-item" :class="'tone-' + topic.tone" :disabled="busy" @click="ask(topic.question)">
            <span class="guide-mark" aria-hidden="true">{{ topic.mark }}</span>
            <span class="guide-copy"><small>{{ topic.name }} · {{ topic.desc }}</small><strong>{{ topic.question }}</strong></span>
            <em aria-hidden="true">↗</em>
          </button>
        </div>
        <div class="guide-assurance">
          <span class="guide-shield" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M12 3 5 6v5c0 4.6 2.9 8.1 7 10 4.1-1.9 7-5.4 7-10V6l-7-3Z"/><path d="m9 12 2.1 2.1L15.2 10"/></svg></span>
          <div><strong>每条回答，都有据可查</strong><p>回答会展示引用的资料名称、版本与适用范围，方便你核对。</p></div>
        </div>
        <div class="guide-human">
          <div><strong>没有找到合适答案？</strong><p>可以带着当前问题转人工咨询，确认共享后由对应部门客服跟进。</p></div>
          <button type="button" :disabled="busy" @click="emit('transfer', draft.trim())">转人工咨询<span aria-hidden="true">→</span></button>
        </div>
      </aside>
    </div>
  </div>

  <div v-else class="history-page">
    <section class="history-heading">
      <div>
        <p class="chat-eyebrow">MY QUESTION HISTORY</p>
        <h1>我的问答记录</h1>
        <p>回看提过的问题、收到的答复和当时引用的资料，也可以搜索记录、补充你的反馈。</p>
      </div>
      <div class="history-metrics" aria-label="问答记录概览">
        <div><strong>{{ history.length }}</strong><span>全部问答</span></div>
        <div><strong>{{ answeredCount }}</strong><span>带资料依据</span></div>
        <div><strong>{{ feedbackCount }}</strong><span>已反馈</span></div>
      </div>
    </section>

    <p v-if="error" role="alert" class="chat-alert"><span aria-hidden="true">!</span>{{ error }}<button type="button" @click="loadHistory">重新加载</button></p>
    <p v-if="notice" role="status" class="chat-toast"><span aria-hidden="true">✓</span>{{ notice }}</p>

    <div v-if="busy && !history.length" class="history-loading" role="status"><div v-for="index in 3" :key="index" class="history-skeleton"></div><span class="sr">正在读取记录…</span></div>
    <div v-else-if="!history.length && !error" class="history-empty">
      <span class="history-empty-art" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round"><path d="M20.5 11.5a8.2 8.2 0 0 1-8.4 8.1H4l-1.8.9 1.2-3.7A8.2 8.3 0 1 1 20.5 11.5Z"/><path d="M8 11.5h.01M12 11.5h.01M16 11.5h.01"/></svg></span>
      <p class="history-empty-kicker">你的问答足迹</p><h2>还没有问答记录</h2>
      <p>问一个校园事务问题，答复和资料引用就会保存在这里，方便随时回来查看。</p>
      <button type="button" @click="emit('navigate', '在线问答')">去提第一个问题<span aria-hidden="true">→</span></button>
    </div>
    <template v-else-if="history.length">
      <div class="history-toolbar">
        <label class="history-search">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="10.8" cy="10.8" r="6.8"/><path d="m16 16 4.5 4.5"/></svg>
          <input v-model="historyQuery" type="search" aria-label="搜索问答记录" placeholder="搜索问题、答复或资料名称…">
          <button v-if="historyQuery" type="button" aria-label="清除搜索" @click="historyQuery = ''">×</button>
        </label>
        <div class="history-tabs" role="group" aria-label="按答复类型筛选">
          <button v-for="tab in historyTabs" :key="tab.value" type="button" :aria-pressed="historyFilter === tab.value" :class="{ active: historyFilter === tab.value }" @click="historyFilter = tab.value">{{ tab.label }}<b>{{ tab.count }}</b></button>
        </div>
      </div>
      <div class="history-summary">
        <p>{{ historySummary }}<span v-if="historyQuery.trim()"> · 搜索“{{ historyQuery.trim() }}”</span></p>
        <button v-if="historyQuery.trim() || historyFilter !== 'ALL'" type="button" @click="clearHistoryFilters">清除搜索和筛选</button>
      </div>
      <div v-if="!filteredHistory.length" class="history-no-match">
        <span aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round"><circle cx="10.8" cy="10.8" r="6.8"/><path d="m16 16 4.5 4.5M8.3 10.8h5"/></svg></span>
        <h2>没有找到匹配的记录</h2><p>换一个关键词试试，或者清除当前筛选查看全部问答。</p>
        <button type="button" @click="clearHistoryFilters">查看全部记录</button>
      </div>
      <div v-else class="history-list">
        <AnswerCard v-for="item in filteredHistory" :key="item.id" :item="item" :busy="busy" historical @choose="choose" @followup="followup" @end="endConversation" @vote="vote" @detail="saveDetail" @transfer="emit('transfer', $event)" />
      </div>
    </template>
  </div>
</template>

<style scoped>
.chat-page, .history-page { padding-top: clamp(16px, 2vw, 24px); }
.chat-eyebrow { display: flex; align-items: center; gap: 7px; margin: 0 0 9px; color: #3c6ae8; font-size: .68rem; font-weight: 700; letter-spacing: .13em; }
.chat-eyebrow>span { display: grid; place-items: center; width: 20px; height: 20px; border-radius: 7px; background: #e7efff; color: #4b78ed; font-size: .78rem; }
.chat-hero { position: relative; overflow: hidden; display: flex; align-items: center; justify-content: space-between; gap: 28px; min-height: 196px; padding: clamp(25px, 2.7vw, 35px) clamp(26px, 3.3vw, 44px); border: 1px solid #dce8fa; border-radius: 25px; background: radial-gradient(circle at 90% 4%, #bdd8ff9c 0%, transparent 33%), radial-gradient(circle at 8% 115%, #d8cbff70 0%, transparent 31%), linear-gradient(118deg, #f0f6ff 0%, #f9fbff 52%, #edf4ff 100%); box-shadow: 0 19px 41px #315ba214; }
.chat-hero::after { content: ''; position: absolute; right: 27%; top: 0; bottom: 0; width: 1px; background: linear-gradient(180deg, transparent, #c9dbf766, transparent); transform: rotate(17deg); pointer-events: none; }
.chat-hero-copy { position: relative; z-index: 2; min-width: 0; }
.chat-hero h1 { margin: 0; color: #122340; font: 700 clamp(2.05rem, 2.9vw, 2.8rem)/1.28 var(--serif); letter-spacing: .015em; }
.chat-lead { max-width: 46em; margin: 10px 0 0; color: #607492; font-size: .87rem; line-height: 1.8; }
.trust-list { display: flex; flex-wrap: wrap; gap: 7px 13px; margin-top: 13px; }
.trust-list span { display: inline-flex; align-items: center; gap: 5px; color: #4c6285; font-size: .7rem; font-weight: 500; }
.trust-list i { display: grid; place-items: center; width: 16px; height: 16px; border-radius: 50%; background: #dff5ec; color: #178762; font-size: .6rem; font-style: normal; font-weight: 700; }
.chat-hero-art { position: relative; flex: none; width: 190px; height: 150px; margin-right: 17px; }
.hero-ring { position: absolute; border: 1px solid #7ba8ff40; border-radius: 50%; }
.ring-one { width: 170px; height: 170px; left: 12px; top: -12px; }
.ring-two { width: 133px; height: 133px; left: 31px; top: 8px; border-style: dashed; border-color: #4b80f249; transform: rotate(-18deg); }
.answer-orb { position: absolute; z-index: 2; display: grid; place-items: center; left: 47px; top: 24px; width: 100px; height: 100px; border: 1px solid #ffffffa6; border-radius: 50%; color: #fff; background: radial-gradient(circle at 31% 23%, #d4e8ff 0%, #85b6ff 21%, #4a82fa 49%, #2b56d0 77%, #18358d 100%); box-shadow: 0 18px 30px #2a59c955, inset -7px -10px 18px #102b8059, inset 3px 4px 10px #ffffff4d; }
.answer-orb::after { content: ''; position: absolute; inset: -9px; border: 1px solid #ffffff85; border-radius: 50%; pointer-events: none; }
.answer-orb svg { width: 43px; height: 43px; filter: drop-shadow(0 4px 5px #102f8a44); }
.hero-float { position: absolute; z-index: 3; display: inline-flex; align-items: center; gap: 5px; padding: 6px 9px; border: 1px solid #ffffffcc; border-radius: 9px; background: #fffffff0; color: #3e5b95; font-size: .62rem; font-weight: 600; box-shadow: 0 9px 19px #315ca52b; }
.float-book { right: -7px; bottom: 9px; transform: rotate(3deg); }
.float-book i { width: 13px; height: 15px; border-radius: 2px 4px 4px 2px; background: linear-gradient(135deg, #ffd697, #f6ae57); box-shadow: 2px 0 0 #fff, 3px 0 0 #edb469; }
.float-spark { left: -2px; top: 15px; width: 27px; height: 27px; justify-content: center; padding: 0; border-radius: 9px; color: #e7a23c; font-size: .9rem; transform: rotate(-9deg); }

.chat-alert { display: flex; align-items: center; gap: 8px; margin: 14px 0 0; padding: 10px 13px; border: 1px solid #f3c2bc; border-radius: 11px; background: #fff5f4; color: #a2342a; font-size: .79rem; line-height: 1.65; }
.chat-alert>span { display: grid; place-items: center; flex: none; width: 18px; height: 18px; border-radius: 50%; background: #f9d8d4; font-size: .65rem; font-weight: 700; }
.chat-alert button { margin-left: auto; flex: none; padding: 3px 8px; border: 0; border-radius: 6px; background: #fbe0dd; color: #9f2c22; font-size: .72rem; font-weight: 600; }
.chat-toast { display: inline-flex; align-items: center; gap: 7px; margin: 14px 0 0; padding: 8px 12px; border: 1px solid #c4e8d5; border-radius: 10px; background: #f0fbf5; color: #1a6e4d; font-size: .76rem; line-height: 1.6; }
.chat-toast>span { display: grid; place-items: center; width: 17px; height: 17px; border-radius: 50%; background: #2c9c6b; color: #fff; font-size: .6rem; font-weight: 700; }

.chat-shell { display: grid; grid-template-columns: minmax(0, 1.58fr) minmax(300px, .82fr); align-items: start; gap: 22px; margin-top: 22px; }
.chat-primary { min-width: 0; }
.ask-composer { position: relative; padding: 22px 23px 18px; border: 1px solid #dce7f7; border-radius: 23px; background: #fff; box-shadow: 0 16px 40px #29457614; }
.ask-composer::before { content: ''; position: absolute; top: -1px; left: 26px; right: 26px; height: 3px; border-radius: 0 0 4px 4px; background: linear-gradient(90deg, #3d6ff4, #6f8cff 48%, #f8bd68); opacity: .86; }
.ask-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 14px; margin-bottom: 13px; }
.ask-label { display: block; margin: 0; color: #182b4a; font: 650 1.06rem/1.4 var(--serif); }
.ask-head p { margin: 3px 0 0; color: #8d9bb3; font-size: .71rem; line-height: 1.6; }
.ask-ready { display: inline-flex; align-items: center; gap: 6px; flex: none; margin-top: 2px; padding: 4px 9px; border: 1px solid #d3eee3; border-radius: 999px; background: #f3fbf7; color: #298162; font-size: .62rem; font-weight: 600; line-height: 1.5; white-space: nowrap; }
.ask-ready i { width: 5px; height: 5px; border-radius: 50%; background: #32b385; }
.ask-ready.working { border-color: #d5e1f8; color: #4267c6; background: #f3f7ff; }
.ask-ready.working i { background: #4c7bf0; animation: pulse 1s ease-in-out infinite; }
@keyframes pulse { 50% { opacity: .35; transform: scale(.75); } }
.ask-input-wrap { position: relative; border: 1px solid #d8e3f3; border-radius: 15px; background: #f8faff; transition: border-color .16s, box-shadow .16s, background .16s; }
.ask-input-wrap:focus-within { border-color: #6b96fb; background: #fff; box-shadow: 0 0 0 4px #3b6ef518; }
.ask-input-wrap textarea { display: block; width: 100%; min-height: 116px; padding: 14px 16px 32px; resize: vertical; border: 0; outline: 0; background: transparent; color: #1c2d4c; font-size: .91rem; line-height: 1.8; }
.ask-input-wrap textarea::placeholder { color: #a2aec2; }
.ask-count { position: absolute; right: 13px; bottom: 9px; color: #a5b0c4; font-size: .64rem; font-variant-numeric: tabular-nums; pointer-events: none; }
.ask-suggestions { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; margin-top: 11px; }
.ask-suggestions>span { margin-right: 2px; color: #96a3b9; font-size: .66rem; }
.ask-suggestions button { padding: 4px 9px; border: 1px solid #dfe8f6; border-radius: 999px; background: #fff; color: #5c76a2; font-size: .66rem; line-height: 1.55; transition: border-color .15s, background .15s, color .15s; }
.ask-suggestions button:hover:enabled { border-color: #a9c1f2; background: #f2f7ff; color: #335ecb; }
.ask-actions { display: flex; align-items: center; flex-wrap: wrap; gap: 9px; margin-top: 13px; }
.ask-actions>small { display: inline-flex; align-items: center; gap: 5px; margin-right: auto; color: #8292ab; font-size: .67rem; line-height: 1.5; }
.ask-actions>small svg { flex: none; width: 15px; height: 15px; color: #6487c8; }
.ask-shortcut { display: inline-flex; align-items: center; gap: 3px; color: #9da9bb; font-size: .6rem; white-space: nowrap; }
.ask-shortcut kbd { min-width: 22px; padding: 1px 4px; border: 1px solid #dfe6f1; border-radius: 4px; background: #f9fbff; color: #8191a9; font: 500 .56rem/1.6 ui-monospace, Consolas, monospace; text-align: center; }
.ask-shortcut i { font-style: normal; color: #a9b5c7; }
.ask-shortcut span { margin-left: 2px; }
.ask-send { display: inline-flex; align-items: center; justify-content: center; gap: 8px; flex: none; min-width: 130px; padding: 10px 18px; border: 0; border-radius: 11px; background: linear-gradient(135deg, #3d6ef5, #5885f8); color: #fff; font-size: .84rem; font-weight: 650; box-shadow: 0 9px 20px #3b6ef53d; transition: transform .15s, box-shadow .15s, filter .15s; }
.ask-send:hover:enabled { transform: translateY(-1px); filter: brightness(1.04); box-shadow: 0 12px 23px #3b6ef54d; }
.ask-send:disabled { background: #c9d7f4; box-shadow: none; }
.ask-send svg { width: 16px; height: 16px; }
.answer-stream { display: grid; gap: 15px; margin-top: 17px; }
.chat-welcome { display: flex; align-items: center; flex-wrap: wrap; gap: 12px 15px; padding: 19px 21px; border: 1px dashed #cbdbf3; border-radius: 19px; background: linear-gradient(120deg, #f9fbff, #f2f7ff); }
.welcome-mark { display: grid; place-items: center; flex: none; width: 45px; height: 45px; border: 1px solid #dbe8fb; border-radius: 14px; background: #fff; color: #648be2; box-shadow: 0 7px 15px #3e65b513; }
.welcome-mark svg { width: 25px; height: 25px; }
.welcome-copy { flex: 1; min-width: 180px; }
.welcome-copy h2 { margin: 0; color: #293d5f; font: 650 .94rem/1.4 var(--serif); }
.welcome-copy p { max-width: 42em; margin: 4px 0 0; color: #8796ae; font-size: .71rem; line-height: 1.75; }
.welcome-flow { display: flex; flex: 0 0 100%; align-items: center; flex-wrap: wrap; gap: 7px 10px; padding-top: 12px; border-top: 1px solid #e2ebf7; color: #8493ab; font-size: .67rem; }
.welcome-flow span { display: inline-flex; align-items: center; gap: 5px; }
.welcome-flow b { display: grid; place-items: center; width: 17px; height: 17px; border-radius: 50%; background: #e8f0ff; color: #5275cb; font-size: .57rem; font-weight: 700; }
.welcome-flow i { color: #bdc8d9; font-style: normal; }

.guide-panel { position: sticky; top: 20px; min-width: 0; padding: 22px 21px 19px; border: 1px solid #e0e9f6; border-radius: 22px; background: #fff; box-shadow: 0 16px 38px #29417312; }
.guide-head { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
.guide-head p { margin: 0 0 2px; color: #3d6df1; font-size: .62rem; font-weight: 700; letter-spacing: .15em; }
.guide-head h2 { margin: 0; color: #172a49; font: 650 1.1rem/1.45 var(--serif); }
.guide-head>span { flex: none; padding: 3px 8px; border: 1px solid #e1e9f5; border-radius: 7px; background: #f9fbff; color: #8a9bb4; font-size: .62rem; }
.guide-desc { margin: 6px 0 14px; color: #8f9db5; font-size: .69rem; line-height: 1.65; }
.guide-list { display: grid; gap: 8px; }
.guide-item { position: relative; display: flex; align-items: center; gap: 10px; width: 100%; min-width: 0; padding: 10px 10px; border: 1px solid #e5edf8; border-radius: 13px; background: #fbfdff; text-align: left; transition: transform .16s ease, border-color .16s, box-shadow .16s, background .16s; }
.guide-item:hover:enabled { transform: translateX(2px); border-color: #bfd1f2; background: #fff; box-shadow: 0 8px 17px #3653a114; }
.guide-mark { display: grid; place-items: center; flex: none; width: 36px; height: 36px; border-radius: 11px; font: 650 .92rem/1 var(--serif); }
.guide-item.tone-blue .guide-mark { color: #315fe6; background: #e7efff; }
.guide-item.tone-violet .guide-mark { color: #684bd7; background: #edeafe; }
.guide-item.tone-green .guide-mark { color: #168066; background: #e0f6ee; }
.guide-item.tone-amber .guide-mark { color: #9c6609; background: #fff1d9; }
.guide-item.tone-sky .guide-mark { color: #1b78a5; background: #e2f3fd; }
.guide-copy { display: flex; flex-direction: column; gap: 2px; flex: 1; min-width: 0; }
.guide-copy small { overflow: hidden; color: #8e9db5; font-size: .6rem; line-height: 1.4; text-overflow: ellipsis; white-space: nowrap; }
.guide-copy strong { overflow: hidden; color: #2a3e60; font-size: .79rem; font-weight: 600; line-height: 1.5; text-overflow: ellipsis; white-space: nowrap; }
.guide-item em { flex: none; display: grid; place-items: center; width: 24px; height: 24px; border-radius: 50%; background: #f1f5fc; color: #7995c8; font-size: .8rem; font-style: normal; transition: background .16s, color .16s, transform .16s; }
.guide-item:hover:enabled em { background: #3d6df1; color: #fff; transform: translateX(1px); }
.guide-assurance { display: flex; align-items: flex-start; gap: 9px; margin-top: 14px; padding: 11px 11px; border-radius: 12px; background: #f4f8ff; }
.guide-shield { display: grid; place-items: center; flex: none; width: 27px; height: 27px; border-radius: 8px; background: #e4eeff; color: #557ddc; }
.guide-shield svg { width: 16px; height: 16px; }
.guide-assurance strong { display: block; color: #48618e; font-size: .7rem; font-weight: 650; line-height: 1.5; }
.guide-assurance p { margin: 2px 0 0; color: #8597b3; font-size: .65rem; line-height: 1.7; }
.guide-human { margin-top: 13px; padding-top: 12px; border-top: 1px solid #edf2f9; }
.guide-human strong { display: block; color: #506280; font-size: .7rem; font-weight: 650; }
.guide-human p { margin: 2px 0 8px; color: #8a99b1; font-size: .65rem; line-height: 1.7; }
.guide-human button { display: inline-flex; align-items: center; gap: 6px; padding: 0; border: 0; background: transparent; color: #3864df; font-size: .7rem; font-weight: 650; }
.guide-human button span { font-size: .9rem; transition: transform .16s; }
.guide-human button:hover:enabled span { transform: translateX(2px); }

.history-heading { display: flex; align-items: flex-end; justify-content: space-between; gap: 26px; padding: 6px 3px 1px; }
.history-heading h1 { margin: 0; color: #132440; font: 700 clamp(2.1rem, 3vw, 2.8rem)/1.3 var(--serif); letter-spacing: .015em; }
.history-heading>div:first-child>p:last-child { max-width: 44em; margin: 9px 0 0; color: #71839f; font-size: .86rem; line-height: 1.8; }
.history-eyebrow { color: #3d6de9; letter-spacing: .14em; font-weight: 700; }
.history-metrics { display: flex; flex: none; align-items: center; gap: 2px; padding: 11px 7px; border: 1px solid #dfe8f5; border-radius: 17px; background: #ffffffc9; box-shadow: 0 9px 24px #3353880f; }
.history-metrics>div { display: flex; flex-direction: column; align-items: center; gap: 1px; min-width: 82px; padding: 2px 14px; border-right: 1px solid #e5edf8; }
.history-metrics>div:last-child { border-right: 0; }
.history-metrics strong { color: #263f72; font: 650 1.26rem/1.35 var(--serif); font-variant-numeric: tabular-nums; }
.history-metrics span { color: #8b9cb6; font-size: .62rem; white-space: nowrap; }
.history-toolbar { display: flex; align-items: center; flex-wrap: wrap; gap: 12px; margin-top: 22px; padding: 12px 13px; border: 1px solid #dfe9f6; border-radius: 17px; background: #fff; box-shadow: 0 11px 29px #2b467212; }
.history-search { position: relative; display: flex; align-items: center; flex: 1 1 290px; gap: 8px; min-width: 0; height: 39px; padding: 0 12px; border: 1px solid #dce7f5; border-radius: 10px; background: #f8faff; transition: border-color .15s, box-shadow .15s, background .15s; }
.history-search:focus-within { border-color: #6b96fb; background: #fff; box-shadow: 0 0 0 3px #3b6ef518; }
.history-search>svg { flex: none; width: 17px; height: 17px; color: #7f97c0; }
.history-search input { flex: 1; min-width: 0; height: 100%; padding: 0; border: 0; outline: 0; background: transparent; color: #23395d; font-size: .8rem; }
.history-search input::placeholder { color: #9aa9be; }
.history-search input::-webkit-search-cancel-button { display: none; }
.history-search button { flex: none; display: grid; place-items: center; width: 23px; height: 23px; padding: 0; border: 0; border-radius: 50%; background: #e9f0fb; color: #647fa9; font-size: .9rem; line-height: 1; }
.history-tabs { display: flex; flex-wrap: wrap; gap: 4px; }
.history-tabs button { display: inline-flex; align-items: center; gap: 5px; padding: 7px 10px; border: 1px solid transparent; border-radius: 9px; background: transparent; color: #6f82a0; font-size: .71rem; line-height: 1.5; transition: background .15s, border-color .15s, color .15s; }
.history-tabs button b { font-size: .62rem; font-weight: 650; opacity: .7; }
.history-tabs button:hover { background: #f3f7ff; color: #3c64cb; }
.history-tabs button.active { border-color: #d1e0fd; background: #edf4ff; color: #3260dc; font-weight: 650; }
.history-summary { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin: 11px 4px 0; color: #8a9ab2; font-size: .7rem; line-height: 1.6; }
.history-summary p { margin: 0; }
.history-summary button { flex: none; padding: 2px 4px; border: 0; background: transparent; color: #4b70d2; font-size: .69rem; font-weight: 600; }
.history-summary button:hover { text-decoration: underline; }
.history-list { display: grid; gap: 15px; margin-top: 12px; }
.history-empty, .history-no-match { display: flex; flex-direction: column; align-items: center; margin-top: 18px; padding: 58px 24px 54px; border: 1px solid #dce8f7; border-radius: 23px; background: radial-gradient(circle at 50% 10%, #eaf2ff 0%, transparent 35%), #fff; text-align: center; box-shadow: 0 16px 38px #29417312; }
.history-empty-art, .history-no-match>span { display: grid; place-items: center; width: 76px; height: 76px; margin-bottom: 15px; border: 1px solid #d7e6fb; border-radius: 25px; background: linear-gradient(145deg, #edf4ff, #f4efff); color: #5881df; box-shadow: 0 13px 27px #4166b824; }
.history-empty-art svg { width: 34px; height: 34px; }
.history-empty-kicker { margin: 0 0 4px; color: #7091d2; font-size: .63rem; font-weight: 700; letter-spacing: .14em; }
.history-empty h2, .history-no-match h2 { margin: 0; color: #243b61; font: 650 1.23rem/1.5 var(--serif); }
.history-empty>p:not(.history-empty-kicker), .history-no-match p { max-width: 32em; margin: 6px 0 18px; color: #8495ae; font-size: .8rem; line-height: 1.8; }
.history-empty button, .history-no-match button { display: inline-flex; align-items: center; gap: 7px; padding: 9px 17px; border: 0; border-radius: 10px; background: linear-gradient(135deg, #3d6ef5, #5885f8); color: #fff; font-size: .79rem; font-weight: 650; box-shadow: 0 8px 17px #3b6ef536; }
.history-no-match>span { background: #f2f6fd; color: #8ca6d4; box-shadow: none; }
.history-no-match>span svg { width: 32px; height: 32px; }
.history-loading { display: grid; gap: 12px; margin-top: 22px; }
.history-skeleton { display: block; height: 146px; border: 1px solid #e3ebf7; border-radius: 18px; background: linear-gradient(90deg, #f7faff 20%, #eaf1fc 40%, #f7faff 60%); background-size: 300% 100%; animation: shimmer 1.3s linear infinite; }
@keyframes shimmer { to { background-position: -300% 0; } }

@media (max-width: 1160px) {
  .chat-shell { grid-template-columns: 1fr; }
  .guide-panel { position: static; }
  .guide-list { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .history-heading { align-items: flex-start; flex-direction: column; gap: 16px; }
  .history-metrics>div { min-width: 100px; }
}
@media (max-width: 780px) {
  .chat-hero-art { display: none; }
  .chat-hero { min-height: 0; border-radius: 21px; }
  .history-metrics { width: 100%; justify-content: space-between; }
  .history-metrics>div { flex: 1; min-width: 0; padding-inline: 8px; }
}
@media (max-width: 680px) {
  .chat-page, .history-page { padding-top: 16px; }
  .chat-hero { padding: 23px 19px; }
  .chat-hero h1 { font-size: 2rem; }
  .chat-lead { font-size: .81rem; }
  .chat-shell { gap: 15px; margin-top: 15px; }
  .ask-composer { padding: 19px 15px 15px; border-radius: 19px; }
  .ask-head { flex-direction: column; gap: 8px; }
  .ask-input-wrap textarea { min-height: 102px; font-size: .86rem; }
  .ask-actions>small { flex-basis: 100%; margin-bottom: 2px; }
  .ask-shortcut { display: none; }
  .ask-send { flex: 1; }
  .chat-welcome { padding: 16px; }
  .welcome-flow { display: none; }
  .guide-panel { padding: 19px 15px 16px; border-radius: 19px; }
  .guide-list { grid-template-columns: 1fr; }
  .history-heading h1 { font-size: 2rem; }
  .history-metrics { padding: 9px 3px; }
  .history-metrics strong { font-size: 1.1rem; }
  .history-metrics span { font-size: .57rem; }
  .history-toolbar { gap: 8px; margin-top: 17px; padding: 10px; border-radius: 15px; }
  .history-tabs { width: 100%; }
  .history-tabs button { flex: 1; justify-content: center; padding: 7px 4px; font-size: .67rem; white-space: nowrap; }
  .history-toolbar .history-search { flex-basis: 100%; }
  .history-summary { flex-wrap: wrap; }
  .history-empty, .history-no-match { padding: 40px 18px 38px; border-radius: 19px; }
}
@media (max-width: 380px) {
  .chat-hero h1, .history-heading h1 { font-size: 1.8rem; }
  .history-tabs button { font-size: .62rem; gap: 3px; }
  .history-tabs button b { font-size: .56rem; }
}
</style>
