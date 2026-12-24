<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { readPublishedSource } from './module.js'

const props = defineProps({ item: { type: Object, required: true }, busy: Boolean, historical: Boolean })
const emit = defineEmits(['choose', 'transfer', 'vote', 'detail', 'followup', 'end'])
const resultNames = { ANSWERED: '已回答', CLARIFY: '需要补充', RELATED: '相关资料', NO_EVIDENCE: '资料不足', OUT_OF_SCOPE: '超出服务范围', CONFLICT: '资料存在分歧', UNAVAILABLE: '知识服务暂不可用' }
const votes = { HELPFUL: '有帮助', INCOMPLETE: '信息不全', INCORRECT: '内容有误' }
const transferText = computed(() => props.item.contextQuestion && props.item.text !== props.item.contextQuestion
  ? props.item.contextQuestion + '（' + props.item.text + '）' : props.item.text)
const timeFormat = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'short', timeStyle: 'short' })
function toneOf(entry) {
  if (entry.streaming || entry.kind === 'ANSWERED') return 'positive'
  return ['CONFLICT', 'UNAVAILABLE', 'OUT_OF_SCOPE'].includes(entry.kind) ? 'critical' : 'caution'
}
const resultTone = computed(() => toneOf(props.item))
const turns = computed(() => Array.isArray(props.item.turns) ? props.item.turns : [])
const now = ref(Date.now())
const convActive = computed(() => props.item.conversationStatus === 'ACTIVE'
  && (!props.item.conversationExpiresAt || new Date(props.item.conversationExpiresAt).getTime() > now.value))
const canChoose = computed(() => props.item.conversationId == null || convActive.value)
const conversationVisible = computed(() => Boolean(props.item.conversationId) && (turns.value.length > 0 || convActive.value))
const endedLabel = computed(() => props.item.conversationEndReason === 'USER' ? '已手动结束'
  : props.item.conversationEndReason === 'EXPIRED' ? '超时已自动结束' : '已结束')
const conversationStatus = computed(() => convActive.value ? '进行中 · 30 分钟无新消息自动结束' : endedLabel.value)
const followDraft = ref('')

// 参考资料弹窗：点击来源卡片打开引用文档全文
const sourceOpen = ref(false)
const sourceLoading = ref(false)
const sourceError = ref('')
const sourceDoc = ref(null)
const sourceEvidence = ref(null)
let sourceRequest = 0
async function openSource(evidence) {
  if (!evidence) return
  const request = ++sourceRequest
  sourceOpen.value = true
  sourceEvidence.value = evidence
  sourceDoc.value = null
  sourceError.value = ''
  sourceLoading.value = true
  try {
    const doc = await readPublishedSource(evidence)
    if (request !== sourceRequest) return
    sourceDoc.value = doc
  } catch (error) {
    if (request !== sourceRequest) return
    sourceError.value = error?.status === 404
      ? '这份参考资料已下架或不在有效期内，暂时无法查看全文。'
      : (error?.message || '资料加载失败，请稍后重试。')
  } finally {
    if (request === sourceRequest) sourceLoading.value = false
  }
}
function closeSource() {
  sourceRequest += 1
  sourceOpen.value = false
  sourceLoading.value = false
  sourceDoc.value = null
  sourceError.value = ''
  sourceEvidence.value = null
}
function onSourceKey(event) {
  if (event.key === 'Escape' && sourceOpen.value) closeSource()
}

const detail = ref(props.item.feedbackDetail || '')
const detailOpen = ref(false)
const savedDetail = computed(() => props.item.feedbackDetail || '')
const detailChanged = computed(() => detail.value.trim() !== savedDetail.value)
const copied = ref(false)
let copyTimer
let clock
watch(() => [props.item.id, props.item.feedbackDetail], () => {
  detail.value = props.item.feedbackDetail || ''
})
watch(() => props.item.id, () => {
  detailOpen.value = false
  copied.value = false
  followDraft.value = ''
})
watch(() => props.item.feedback, value => {
  if (['INCOMPLETE', 'INCORRECT'].includes(value)) detailOpen.value = true
})
onMounted(() => {
  clock = setInterval(() => { now.value = Date.now() }, 10000)
  window.addEventListener('keydown', onSourceKey)
})
function submitDetail() {
  emit('detail', props.item, detail.value.trim())
}
function sendFollowUp() {
  const text = followDraft.value.trim()
  if (!text || props.busy || !convActive.value) return
  emit('followup', text, props.item)
  followDraft.value = ''
}
function turnTransferText(turn) {
  return turn.contextQuestion && turn.text !== turn.contextQuestion
    ? turn.contextQuestion + '（' + turn.text + '）' : turn.text
}
async function copyAnswer() {
  const text = String(props.item.answer || '')
  if (!text) return
  try {
    await navigator.clipboard.writeText(text)
  } catch {
    const field = document.createElement('textarea')
    field.value = text
    field.setAttribute('readonly', '')
    field.style.position = 'fixed'
    field.style.opacity = '0'
    document.body.appendChild(field)
    field.select()
    document.execCommand('copy')
    field.remove()
  }
  copied.value = true
  clearTimeout(copyTimer)
  copyTimer = setTimeout(() => { copied.value = false }, 1800)
}
onBeforeUnmount(() => {
  clearTimeout(copyTimer)
  clearInterval(clock)
  window.removeEventListener('keydown', onSourceKey)
})
</script>

<template>
  <article class="reply chat-reply" :class="'result-' + resultTone">
    <header class="reply-head">
      <span class="reply-kind">
        <svg v-if="item.kind === 'ANSWERED' && !item.streaming" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.3" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="m5 12.5 4.2 4.2L19 6.8"/></svg>
        <svg v-else-if="item.streaming" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><path d="M12 3.5v3M12 17.5v3M3.5 12h3M17.5 12h3M6 6l2.1 2.1M15.9 15.9 18 18M18 6l-2.1 2.1M8.1 15.9 6 18"/></svg>
        <svg v-else viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><path d="M12 8v5.5M12 16.8h.01"/></svg>
        <span>{{ item.streaming ? '正在生成答复' : (resultNames[item.kind] || item.kind) }}</span>
      </span>
      <div class="reply-meta">
        <time v-if="!item.streaming" :datetime="item.answeredAt">{{ timeFormat.format(new Date(item.answeredAt)) }}</time>
        <button v-if="!item.streaming && item.answer" type="button" class="copy-btn" :class="{ copied }" :aria-label="copied ? '已复制答复' : '复制答复'" @click="copyAnswer">
          <svg v-if="!copied" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="8" y="8" width="12" height="12" rx="2"/><path d="M16 8V6a2 2 0 0 0-2-2H6a2 2 0 0 0-2 2v8a2 2 0 0 0 2 2h2"/></svg>
          <svg v-else viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.1" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="m5 12.5 4.2 4.2L19 6.8"/></svg>
          <span aria-live="polite">{{ copied ? '已复制' : '复制' }}</span>
        </button>
      </div>
    </header>

    <h2 class="reply-question"><span class="quote-mark" aria-hidden="true">问</span><span>{{ transferText }}</span></h2>
    <div class="reply-answer" :aria-busy="item.streaming || undefined">
      <span class="answer-ai" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round"><path d="m12 3 1.9 5.3L19 10l-5.1 1.7L12 17l-1.9-5.3L5 10l5.1-1.7L12 3ZM19 16l.7 1.9 1.8.6-1.8.6L19 21l-.7-1.9-1.8-.6 1.8-.6L19 16Z"/></svg></span>
      <p><span class="answer-text">{{ item.answer }}</span><span v-if="item.streaming" class="streaming-caret" aria-hidden="true">▍</span></p>
    </div>

    <section v-if="item.evidence" class="source-card" aria-label="答复依据">
      <span class="source-icon" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><path d="M12 6.5C10.2 5 7.8 4.3 3.5 4.5v13c4.3-.2 6.7.5 8.5 2 1.8-1.5 4.2-2.2 8.5-2v-13c-4.3-.2-6.7.5-8.5 2Z"/><path d="M12 6.5v13M6.5 8.5h2.8M6.5 12h2.8M14.8 8.5h2.8M14.8 12h2.8"/></svg></span>
      <button type="button" class="source-main source-trigger" :aria-label="'查看参考资料全文：' + item.evidence.title" @click="openSource(item.evidence)">
        <span class="source-title"><small>{{ historical ? '答复时引用' : '资料来源' }}</small><span>引用依据</span></span>
        <strong>{{ item.evidence.title }}</strong>
        <span class="source-hint">点击查看全文 →</span>
      </button>
      <dl class="source-facts">
        <div><dt>版本</dt><dd>{{ item.evidence.version }}</dd></div>
        <div><dt>适用范围</dt><dd>{{ item.evidence.scope }}</dd></div>
      </dl>
    </section>

    <div v-if="item.choices && item.choices.length" class="answer-choices">
      <span>请确认身份</span>
      <button v-for="choice in item.choices" :key="choice" type="button" :disabled="busy || !canChoose" @click="$emit('choose', choice, item.id)">{{ choice }}</button>
    </div>

    <div v-else-if="item.contextQuestion" class="answer-choices">
      <span>{{ item.kind === 'CLARIFY' ? '选择校区' : '更正校区' }}</span>
      <button v-for="campus in ['东校区', '西校区']" :key="campus" type="button" :class="{ selected: campus === item.evidence?.scope }" :disabled="busy || !canChoose || campus === item.evidence?.scope" @click="$emit('choose', campus, item.id)">{{ campus }}</button>
    </div>

    <!-- 卡片内对话窗口：追问与补充信息直接留在原卡片里，不另开新卡片 -->
    <section v-if="conversationVisible" class="conversation" aria-label="卡片内对话窗口">
      <header class="conversation-head">
        <div class="conversation-title"><i aria-hidden="true" :class="{ live: convActive }"></i><strong>对话窗口</strong></div>
        <span class="conversation-status" :class="{ live: convActive }">{{ conversationStatus }}</span>
        <button v-if="convActive" type="button" class="end-conversation" :disabled="busy" @click="$emit('end', item)">对话结束</button>
      </header>

      <div v-if="turns.length" class="conversation-thread">
        <div v-for="turn in turns" :key="turn.id" class="conversation-turn" :class="'result-' + toneOf(turn)">
          <div class="turn-head">
            <span class="turn-kind">{{ turn.streaming ? '正在生成答复' : (resultNames[turn.kind] || turn.kind) }}</span>
            <time v-if="!turn.streaming" :datetime="turn.answeredAt">{{ timeFormat.format(new Date(turn.answeredAt)) }}</time>
          </div>
          <div class="turn-question"><span class="quote-mark" aria-hidden="true">问</span><span>{{ turn.text }}</span></div>
          <div class="turn-answer" :aria-busy="turn.streaming || undefined">
            <span class="answer-ai" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round"><path d="m12 3 1.9 5.3L19 10l-5.1 1.7L12 17l-1.9-5.3L5 10l5.1-1.7L12 3ZM19 16l.7 1.9 1.8.6-1.8.6L19 21l-.7-1.9-1.8-.6 1.8-.6L19 16Z"/></svg></span>
            <p><span class="answer-text">{{ turn.answer }}</span><span v-if="turn.streaming" class="streaming-caret" aria-hidden="true">▍</span></p>
          </div>
          <button v-if="turn.evidence" type="button" class="turn-source" :aria-label="'查看参考资料全文：' + turn.evidence.title" @click="openSource(turn.evidence)">
            <small>资料来源</small>
            <strong>{{ turn.evidence.title }}</strong>
            <span>{{ turn.evidence.version }} · {{ turn.evidence.scope }}</span>
            <em class="source-hint">查看资料 →</em>
          </button>
          <div v-if="turn.choices && turn.choices.length" class="answer-choices">
            <span>请确认身份</span>
            <button v-for="choice in turn.choices" :key="choice" type="button" :disabled="busy || !convActive" @click="$emit('choose', choice, item.id)">{{ choice }}</button>
          </div>
          <footer v-if="!turn.streaming && turn.evidence" class="turn-feedback">
            <span>这个回答有帮助吗？</span>
            <div class="feedback-votes" role="group" aria-label="追问回答反馈">
              <button v-for="(label, value) in votes" :key="value" type="button" :class="['vote-' + value.toLowerCase(), { active: turn.feedback === value }]" :aria-pressed="turn.feedback === value" :disabled="busy" @click="$emit('vote', turn, value)"><span aria-hidden="true">{{ value === 'HELPFUL' ? '✓' : value === 'INCOMPLETE' ? '◐' : '!' }}</span>{{ label }}</button>
            </div>
          </footer>
          <footer v-else-if="!turn.streaming" class="turn-transfer">
            <button type="button" class="transfer-btn" :disabled="busy" @click="$emit('transfer', turnTransferText(turn))">转人工咨询<span aria-hidden="true">→</span></button>
          </footer>
        </div>
      </div>

      <form v-if="convActive" class="conversation-composer" @submit.prevent="sendFollowUp">
        <label class="sr-only" :for="'followup-' + item.id">继续追问或补充信息</label>
        <input :id="'followup-' + item.id" v-model="followDraft" :disabled="busy" maxlength="500" autocomplete="off" placeholder="继续追问或补充信息，例如：需要哪些材料？">
        <span class="follow-count">{{ followDraft.length }} / 500</span>
        <button type="submit" class="followup-send" :disabled="busy || !followDraft.trim()">发送</button>
      </form>
      <p v-else-if="turns.length" class="conversation-ended">对话已结束，如需继续咨询请在上方重新提问。</p>
    </section>

    <footer v-if="!item.streaming && item.evidence" class="reply-feedback">
      <div class="feedback-row">
        <div class="feedback-prompt"><span>这个回答有帮助吗？</span><small>你的评价会帮助我们持续改进</small></div>
        <div class="feedback-votes" role="group" aria-label="回答反馈">
          <button v-for="(label, value) in votes" :key="value" type="button" :class="['vote-' + value.toLowerCase(), { active: item.feedback === value }]" :aria-pressed="item.feedback === value" :disabled="busy" @click="$emit('vote', item, value)"><span aria-hidden="true">{{ value === 'HELPFUL' ? '✓' : value === 'INCOMPLETE' ? '◐' : '!' }}</span>{{ label }}</button>
        </div>
        <button v-if="!detailOpen" type="button" class="detail-toggle" aria-expanded="false" :aria-controls="'feedback-detail-' + item.id" :disabled="busy" @click="detailOpen = true">{{ savedDetail ? '查看 / 修改说明' : '补充说明' }}<small v-if="!savedDetail">选填</small><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="m7 10 5 5 5-5"/></svg></button>
      </div>
      <div v-if="detailOpen" :id="'feedback-detail-' + item.id" class="answer-detail">
        <div class="detail-head"><label :for="'feedback-detail-text-' + item.id">补充说明 <small>选填</small></label><span>{{ detail.length }} / 300</span></div>
        <textarea :id="'feedback-detail-text-' + item.id" v-model="detail" :disabled="busy" rows="2" maxlength="300" placeholder="可以写明具体哪里不清楚、缺少哪些信息，或哪句话有误。"></textarea>
        <div class="detail-foot">
          <p v-if="!item.feedback">先选择上方反馈类型，再保存补充说明。</p>
          <p v-else-if="detailChanged">修改尚未保存。</p>
          <p v-else>补充说明会随这条回答一起保存，仅用于改进答复。</p>
          <div class="detail-actions"><button type="button" class="detail-close" @click="detailOpen = false">收起</button><button type="button" class="save-detail" :disabled="busy || !item.feedback || !detailChanged" @click="submitDetail">保存补充说明</button></div>
        </div>
      </div>
    </footer>

    <div v-else-if="!item.streaming" class="transfer-box">
      <span class="transfer-icon" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><path d="M4 13v-1a8 8 0 0 1 16 0v1"/><rect x="3" y="12" width="4" height="7" rx="1.6"/><rect x="17" y="12" width="4" height="7" rx="1.6"/><path d="M19 19c0 1.4-1.4 2.4-4 2.4"/></svg></span>
      <div class="transfer-copy"><strong>{{ item.kind === 'CLARIFY' ? '补充信息后，仍没有合适的指引？' : '需要更具体的帮助？' }}</strong><p>可以把问题交给人工客服，确认共享后由对应部门继续跟进。</p></div>
      <button type="button" class="transfer-btn" :disabled="busy" @click="$emit('transfer', transferText)">转人工咨询<span aria-hidden="true">→</span></button>
    </div>

    <Teleport to="body">
      <div v-if="sourceOpen" class="source-modal-backdrop" @click.self="closeSource">
        <section class="source-modal" role="dialog" aria-modal="true" aria-labelledby="source-modal-title">
          <header class="source-modal-head">
            <div class="source-modal-title">
              <small>参考资料</small>
              <h3 id="source-modal-title">{{ sourceDoc?.title || sourceEvidence?.title || '参考资料' }}</h3>
            </div>
            <button type="button" class="source-close" @click="closeSource">关闭</button>
          </header>
          <div class="source-modal-content">
            <p v-if="sourceLoading" class="source-state">正在加载资料…</p>
            <p v-else-if="sourceError" class="source-state source-error">{{ sourceError }}</p>
            <template v-else-if="sourceDoc">
              <dl class="source-meta">
                <div><dt>版本</dt><dd>{{ sourceDoc.version }}</dd></div>
                <div><dt>适用范围</dt><dd>{{ sourceDoc.scope }}</dd></div>
                <div v-if="sourceDoc.category"><dt>分类</dt><dd>{{ sourceDoc.category }}</dd></div>
                <div v-if="sourceDoc.validFrom"><dt>有效期</dt><dd>{{ sourceDoc.validFrom }} 至 {{ sourceDoc.validTo || '长期有效' }}</dd></div>
              </dl>
              <p v-if="sourceDoc.sourceTitle" class="source-origin">来源：{{ sourceDoc.sourceTitle }}</p>
              <article class="source-body">{{ sourceDoc.body }}</article>
            </template>
          </div>
        </section>
      </div>
    </Teleport>
  </article>
</template>

<style scoped>
.chat-reply { position: relative; overflow: hidden; padding: 19px 21px 17px; border: 1px solid #dce7f6; border-radius: 19px; background: #fff; box-shadow: 0 11px 29px #29457612; }
.chat-reply::before { content: ''; position: absolute; top: 19px; bottom: 19px; left: 0; width: 3px; border-radius: 0 4px 4px 0; background: linear-gradient(180deg, #3d6ef5, #789cff); opacity: .82; }
.chat-reply.result-caution::before { background: linear-gradient(180deg, #e4a23e, #f6cb7f); }
.chat-reply.result-critical::before { background: linear-gradient(180deg, #d96858, #f3a99d); }
.reply-head { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 6px 10px; }
.reply-kind { display: inline-flex; align-items: center; gap: 5px; padding: 3px 9px 3px 7px; border: 1px solid #c7ead9; border-radius: 999px; background: #edf9f4; color: #207c5b; font-size: .65rem; font-weight: 650; line-height: 1.5; }
.reply-kind svg { width: 12px; height: 12px; }
.result-caution .reply-kind { border-color: #f2d9ab; background: #fff6e6; color: #96620d; }
.result-critical .reply-kind { border-color: #f1c9c2; background: #fff1ef; color: #ad4238; }
.reply-meta { display: flex; align-items: center; gap: 7px; color: #94a2b8; font-size: .65rem; }
.reply-meta time { white-space: nowrap; }
.copy-btn { display: inline-flex; align-items: center; gap: 4px; padding: 3px 8px; border: 1px solid #e0e9f5; border-radius: 7px; background: #fbfdff; color: #7088ae; font-size: .62rem; line-height: 1.5; transition: border-color .15s, background .15s, color .15s; }
.copy-btn:hover { border-color: #b8cef0; background: #f3f8ff; color: #3862cf; }
.copy-btn.copied { border-color: #bfe4d2; background: #f0faf5; color: #1f825d; }
.copy-btn svg { width: 12px; height: 12px; }
.reply-question { display: flex; align-items: flex-start; gap: 8px; margin: 12px 0 0; color: #203556; font-size: .94rem; font-weight: 650; line-height: 1.7; overflow-wrap: anywhere; }
.quote-mark { display: grid; place-items: center; flex: none; width: 23px; height: 23px; margin-top: 1px; border-radius: 7px; background: #eaf1ff; color: #4f74d7; font: 650 .65rem/1 var(--serif); }
.reply-answer { display: flex; align-items: flex-start; gap: 9px; margin-top: 10px; padding: 12px 13px; border: 1px solid #e5eef9; border-radius: 13px; background: linear-gradient(135deg, #f8fbff, #f4f8ff); }
.answer-ai { display: grid; place-items: center; flex: none; width: 25px; height: 25px; margin-top: 1px; border-radius: 8px; background: linear-gradient(135deg, #4c82fb, #6b7ff5); color: #fff; box-shadow: 0 4px 10px #4a73ee2b; }
.answer-ai svg { width: 15px; height: 15px; }
.reply-answer p, .turn-answer p { flex: 1; min-width: 0; margin: 0; color: #263b5c; font-size: .88rem; line-height: 1.9; white-space: pre-wrap; overflow-wrap: anywhere; }
.streaming-caret { margin-left: 2px; color: #3b6ef5; animation: caret-blink 1s steps(2, start) infinite; }
@keyframes caret-blink { to { visibility: hidden; } }
.source-card { display: grid; grid-template-columns: auto minmax(0, 1fr) auto; align-items: center; gap: 10px; margin-top: 11px; padding: 10px 12px; border: 1px solid #d7e7fb; border-radius: 13px; background: linear-gradient(120deg, #f2f8ff, #f5f9ff); }
.source-icon { display: grid; place-items: center; flex: none; width: 34px; height: 34px; border: 1px solid #d8e8fc; border-radius: 10px; background: #fff; color: #4b7adb; box-shadow: 0 4px 10px #395eb413; }
.source-icon svg { width: 19px; height: 19px; }
.source-main { min-width: 0; }
.source-trigger { display: block; width: 100%; padding: 0; border: 0; background: transparent; color: inherit; font: inherit; text-align: left; cursor: pointer; }
.source-trigger:hover strong { color: #315ec8; }
.source-trigger:focus-visible { outline: 2px solid #3b6ef5; outline-offset: 3px; border-radius: 6px; }
.source-title { display: flex; align-items: center; flex-wrap: wrap; gap: 4px 6px; }
.source-title small { color: #5d7fbf; font-size: .59rem; font-weight: 700; letter-spacing: .03em; }
.source-title span { padding: 1px 5px; border-radius: 4px; background: #e1efff; color: #5a7fc2; font-size: .54rem; font-weight: 600; line-height: 1.55; }
.source-main>strong { display: block; margin-top: 1px; color: #284570; font-size: .77rem; font-weight: 650; line-height: 1.55; overflow-wrap: anywhere; }
.source-hint { display: inline-block; margin-top: 2px; color: #3562df; font-size: .6rem; font-style: normal; font-weight: 600; line-height: 1.5; white-space: nowrap; }
.source-facts { display: flex; align-items: center; flex-wrap: wrap; justify-content: flex-end; gap: 4px 12px; margin: 0; }
.source-facts div { display: flex; align-items: baseline; gap: 5px; padding-left: 11px; border-left: 1px solid #d6e4f6; white-space: nowrap; }
.source-facts div:first-child { padding-left: 0; border-left: 0; }
.source-facts dt { color: #8398bb; font-size: .59rem; }
.source-facts dd { margin: 0; color: #3e5b88; font-size: .66rem; font-weight: 600; }
.answer-choices { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; margin-top: 11px; color: #7486a1; font-size: .66rem; }
.answer-choices>span { margin-right: 2px; }
.answer-choices button { padding: 4px 11px; border: 1px solid #d5e1f2; border-radius: 999px; background: #fff; color: #415b82; font-size: .7rem; line-height: 1.55; transition: border-color .15s, background .15s, color .15s; }
.answer-choices button:hover:enabled { border-color: #8fb0f4; background: #f1f7ff; color: #315ec8; }
.answer-choices button:disabled { opacity: .48; }
.answer-choices button.selected { border-color: #3b6ef5; background: #3b6ef5; color: #fff; opacity: 1; }
.answer-choices button.selected:disabled { opacity: 1; }

/* 卡片内对话窗口 */
.conversation { margin-top: 13px; padding: 12px 12px 11px; border: 1px solid #dce8f7; border-radius: 15px; background: linear-gradient(180deg, #f9fbff, #f6f9ff); }
.conversation-head { display: flex; align-items: center; flex-wrap: wrap; gap: 6px 10px; }
.conversation-title { display: inline-flex; align-items: center; gap: 6px; color: #324b75; font-size: .71rem; }
.conversation-title strong { font-weight: 650; }
.conversation-title i { width: 7px; height: 7px; border-radius: 50%; background: #b6c3d7; }
.conversation-title i.live { background: #2fae7c; box-shadow: 0 0 0 3px #2fae7c22; }
.conversation-status { color: #8494ad; font-size: .62rem; line-height: 1.5; }
.conversation-status.live { color: #3b7a64; }
.end-conversation { margin-left: auto; padding: 4px 11px; border: 1px solid #e3c6c1; border-radius: 999px; background: #fff; color: #a54a40; font-size: .65rem; font-weight: 600; line-height: 1.5; white-space: nowrap; transition: background .15s, border-color .15s; }
.end-conversation:hover:enabled { border-color: #dda9a2; background: #fff3f1; }
.end-conversation:disabled { opacity: .5; }
.conversation-thread { display: grid; gap: 9px; margin-top: 10px; }
.conversation-turn { padding: 9px 10px; border: 1px solid #e1eaf6; border-radius: 11px; background: #fff; }
.conversation-turn.result-caution { border-color: #f1e0bd; background: #fffdf8; }
.conversation-turn.result-critical { border-color: #f1d3ce; background: #fffafa; }
.turn-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.turn-kind { color: #2a7a5f; font-size: .61rem; font-weight: 650; }
.conversation-turn.result-caution .turn-kind { color: #99640f; }
.conversation-turn.result-critical .turn-kind { color: #ad4238; }
.turn-head time { color: #9aa8bc; font-size: .58rem; }
.turn-question { display: flex; align-items: flex-start; gap: 6px; margin-top: 6px; color: #2d4266; font-size: .79rem; font-weight: 650; line-height: 1.65; overflow-wrap: anywhere; }
.turn-question .quote-mark { width: 19px; height: 19px; border-radius: 6px; font-size: .58rem; }
.turn-answer { display: flex; align-items: flex-start; gap: 8px; margin-top: 7px; }
.turn-answer .answer-ai { width: 21px; height: 21px; border-radius: 7px; }
.turn-answer .answer-ai svg { width: 12px; height: 12px; }
.turn-answer p { font-size: .8rem; line-height: 1.8; }
.turn-source { display: flex; align-items: baseline; flex-wrap: wrap; gap: 3px 8px; width: 100%; margin-top: 7px; padding: 6px 8px; border: 1px solid #dce9fb; border-radius: 9px; background: #f4f9ff; color: inherit; font: inherit; text-align: left; cursor: pointer; transition: border-color .15s, background .15s; }
.turn-source:hover { border-color: #a9c4f3; background: #eef6ff; }
.turn-source:focus-visible { outline: 2px solid #3b6ef5; outline-offset: 2px; }
.turn-source small { color: #5d7fbf; font-size: .57rem; font-weight: 700; }
.turn-source strong { flex: 1; min-width: 0; color: #2c4874; font-size: .7rem; font-weight: 650; line-height: 1.5; overflow-wrap: anywhere; }
.turn-source span { color: #6d84aa; font-size: .58rem; white-space: nowrap; }
.turn-source .source-hint { flex: none; margin-top: 0; font-size: .59rem; }

/* 参考资料全文弹窗 */
.source-modal-backdrop { position: fixed; inset: 0; z-index: 1200; display: grid; place-items: center; padding: 20px; background: #17283f8c; }
.source-modal { display: flex; flex-direction: column; width: min(780px, 100%); max-height: 88vh; overflow: hidden; border-radius: 18px; background: #fff; box-shadow: 0 24px 70px #0d1f3973; }
.source-modal-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; padding: 18px 22px 13px; border-bottom: 1px solid #e3ecf8; }
.source-modal-title { min-width: 0; }
.source-modal-title small { display: block; color: #5d7fbf; font-size: .62rem; font-weight: 700; letter-spacing: .04em; }
.source-modal-title h3 { margin: 4px 0 0; color: #203556; font-size: 1rem; font-weight: 650; line-height: 1.55; overflow-wrap: anywhere; }
.source-close { flex: none; padding: 5px 12px; border: 1px solid #d9e5f4; border-radius: 999px; background: #fff; color: #52688d; font-size: .68rem; line-height: 1.5; cursor: pointer; }
.source-close:hover { border-color: #aac2ee; background: #f2f7ff; color: #315ec8; }
.source-modal-content { overflow-y: auto; padding: 14px 22px 22px; }
.source-state { margin: 28px 0; color: #6d7f9c; font-size: .8rem; line-height: 1.7; text-align: center; }
.source-error { color: #ad4238; }
.source-meta { display: flex; flex-wrap: wrap; gap: 6px 16px; margin: 0 0 8px; }
.source-meta div { display: flex; align-items: baseline; gap: 5px; }
.source-meta dt { color: #8398bb; font-size: .62rem; }
.source-meta dd { margin: 0; color: #3e5b88; font-size: .68rem; font-weight: 600; }
.source-origin { margin: 0 0 10px; color: #8a99b1; font-size: .62rem; line-height: 1.6; overflow-wrap: anywhere; }
.source-body { margin: 0; padding: 14px 16px; border: 1px solid #dfe9f6; border-radius: 12px; background: #f8fbff; color: #263b5c; font-size: .86rem; line-height: 1.95; white-space: pre-wrap; overflow-wrap: anywhere; }
.turn-feedback { display: flex; align-items: center; flex-wrap: wrap; gap: 5px 8px; margin-top: 8px; }
.turn-feedback>span { color: #6d7f9c; font-size: .62rem; }
.turn-feedback .feedback-votes button { padding: 3px 7px; font-size: .61rem; }
.turn-transfer { display: flex; justify-content: flex-end; margin-top: 8px; }
.turn-transfer .transfer-btn { padding: 4px 9px; font-size: .63rem; }
.conversation-composer { display: flex; align-items: center; gap: 7px; margin-top: 10px; padding: 5px 6px 5px 10px; border: 1px solid #d6e2f2; border-radius: 12px; background: #fff; transition: border-color .15s, box-shadow .15s; }
.conversation-composer:focus-within { border-color: #7fa4f4; box-shadow: 0 0 0 3px #3b6ef518; }
.conversation-composer input { flex: 1; min-width: 0; height: 32px; padding: 0; border: 0; outline: 0; background: transparent; color: #1f3355; font-size: .78rem; }
.conversation-composer input::placeholder { color: #9fadc2; }
.follow-count { flex: none; color: #a3b0c4; font-size: .58rem; font-variant-numeric: tabular-nums; }
.followup-send { flex: none; padding: 7px 14px; border: 0; border-radius: 9px; background: linear-gradient(135deg, #3d6ef5, #5885f8); color: #fff; font-size: .72rem; font-weight: 650; line-height: 1.5; transition: filter .15s; }
.followup-send:hover:enabled { filter: brightness(1.05); }
.followup-send:disabled { background: #c9d7f4; }
.conversation-ended { margin: 8px 2px 0; color: #8a99b1; font-size: .63rem; line-height: 1.6; }
.sr-only { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0, 0, 0, 0); white-space: nowrap; }

.reply-feedback { margin-top: 13px; padding-top: 12px; border-top: 1px solid #edf2f9; }
.feedback-row { display: flex; align-items: center; flex-wrap: wrap; gap: 7px 10px; }
.feedback-prompt { display: flex; flex-direction: column; gap: 1px; flex: 1 1 110px; min-width: 110px; }
.feedback-prompt span { color: #4e6385; font-size: .72rem; font-weight: 600; line-height: 1.5; }
.feedback-prompt small { color: #9aa8bc; font-size: .59rem; line-height: 1.45; }
.feedback-votes { display: flex; flex-wrap: wrap; gap: 4px; }
.feedback-votes button { display: inline-flex; align-items: center; gap: 4px; padding: 4px 8px; border: 1px solid #dfe8f3; border-radius: 999px; background: #fff; color: #637796; font-size: .66rem; line-height: 1.55; white-space: nowrap; transition: border-color .15s, background .15s, color .15s; }
.feedback-votes button>span { display: grid; place-items: center; width: 13px; height: 13px; border-radius: 50%; background: #eef3fa; font-size: .54rem; font-weight: 700; }
.feedback-votes button:hover:enabled { border-color: #abc2ec; color: #345fc9; }
.feedback-votes .vote-helpful.active { border-color: #87d7b8; background: #e8f9f1; color: #187b58; }
.feedback-votes .vote-helpful.active>span { background: #2ca575; color: #fff; }
.feedback-votes .vote-incomplete.active { border-color: #f0cf8d; background: #fff5e3; color: #95600b; }
.feedback-votes .vote-incomplete.active>span { background: #d5942a; color: #fff; }
.feedback-votes .vote-incorrect.active { border-color: #f0b8b0; background: #fff0ee; color: #ae4036; }
.feedback-votes .vote-incorrect.active>span { background: #d35e54; color: #fff; }
.detail-toggle { display: inline-flex; align-items: center; gap: 3px; flex: none; padding: 4px 1px; border: 0; background: transparent; color: #5578d3; font-size: .65rem; font-weight: 600; line-height: 1.5; white-space: nowrap; }
.detail-toggle small { color: #9baac0; font-size: .58rem; font-weight: 400; }
.detail-toggle svg { width: 12px; height: 12px; }
.detail-toggle:hover:enabled { color: #2e58cb; }
.answer-detail { margin-top: 9px; padding: 10px 11px; border: 1px solid #dfe9f6; border-radius: 12px; background: #f8fbff; }
.detail-head { display: flex; align-items: baseline; justify-content: space-between; gap: 10px; margin-bottom: 6px; }
.detail-head label { color: #445c84; font-size: .69rem; font-weight: 650; }
.detail-head label small { margin-left: 3px; color: #93a3bb; font-size: .58rem; font-weight: 400; }
.detail-head>span { color: #99a9c0; font-size: .6rem; font-variant-numeric: tabular-nums; }
.answer-detail textarea { display: block; width: 100%; min-height: 62px; padding: 8px 10px; resize: vertical; border: 1px solid #d5e1f1; border-radius: 8px; outline: 0; background: #fff; color: #30486d; font-size: .76rem; line-height: 1.7; }
.answer-detail textarea::placeholder { color: #a4b1c5; }
.answer-detail textarea:focus { border-color: #7fa4f4; box-shadow: 0 0 0 3px #3b6ef518; }
.detail-foot { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 7px 10px; margin-top: 7px; }
.detail-foot p { margin: 0; color: #8e9eb6; font-size: .61rem; line-height: 1.6; }
.detail-actions { display: flex; align-items: center; gap: 6px; margin-left: auto; }
.detail-close { padding: 5px 7px; border: 0; border-radius: 7px; background: transparent; color: #7386a5; font-size: .66rem; }
.detail-close:hover { background: #edf3fc; color: #4a659b; }
.save-detail { padding: 5px 12px; border: 1px solid #c8d9f5; border-radius: 999px; background: #fff; color: #3562df; font-size: .67rem; font-weight: 650; white-space: nowrap; transition: background .15s, border-color .15s; }
.save-detail:hover:enabled { border-color: #93b2f2; background: #edf4ff; }
.transfer-box { display: flex; align-items: center; flex-wrap: wrap; gap: 9px 10px; margin-top: 12px; padding: 11px 12px; border: 1px solid #e9e1d4; border-radius: 13px; background: #fffbf5; }
.transfer-icon { display: grid; place-items: center; flex: none; width: 32px; height: 32px; border-radius: 10px; background: #fff0d9; color: #a76b13; }
.transfer-icon svg { width: 18px; height: 18px; }
.transfer-copy { flex: 1; min-width: 150px; }
.transfer-copy strong { display: block; color: #665232; font-size: .72rem; font-weight: 650; line-height: 1.55; }
.transfer-copy p { margin: 1px 0 0; color: #97886f; font-size: .64rem; line-height: 1.65; }
.transfer-btn { display: inline-flex; align-items: center; gap: 4px; flex: none; padding: 6px 11px; border: 1px solid #e0bd8b; border-radius: 9px; background: #fff; color: #96600e; font-size: .69rem; font-weight: 650; line-height: 1.5; transition: background .15s, border-color .15s; }
.transfer-btn:hover:enabled { border-color: #d5a563; background: #fff4e1; }
@media (max-width: 680px) {
  .chat-reply { padding: 16px 15px 15px; border-radius: 17px; }
  .source-card { grid-template-columns: auto minmax(0, 1fr); align-items: start; }
  .source-facts { grid-column: 1 / -1; justify-content: flex-start; padding-top: 8px; border-top: 1px solid #dce8f8; }
  .source-facts div:first-child { padding-left: 0; }
  .feedback-votes { order: 3; width: 100%; }
  .feedback-votes button { flex: 1; justify-content: center; }
  .detail-toggle { margin-left: auto; }
  .transfer-btn { width: 100%; justify-content: center; }
  .conversation { padding: 10px 9px 9px; }
  .conversation-composer { flex-wrap: wrap; }
  .conversation-composer input { flex-basis: 100%; }
  .follow-count { margin-left: auto; }
  .conversation-turn .answer-choices button { flex: 1; }
}
</style>
