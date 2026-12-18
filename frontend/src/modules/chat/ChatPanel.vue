<script setup>
import { ref, watch } from 'vue'
import { topics } from '../knowledge/module.js'

import { askQuestion, askQuestionStream, readHistory, saveFeedback } from './module.js'
import AnswerCard from './AnswerCard.vue'

const props = defineProps({ page: String })
const emit = defineEmits(['transfer','navigate','busy'])
const draft = ref(''), turns = ref([]), history = ref([])
const busy = ref(false), error = ref(''), notice = ref('')
const questions = [...topics, { name: '校园卡', question: '校园卡去哪里补办？', mark: '补' }]

async function run(action, failure) {
  if (busy.value) return
  busy.value = true
  emit('busy', true)
  error.value = ''; notice.value = ''
  try {

    await action()
  } catch { error.value = failure }
  finally { busy.value = false; emit('busy', false) }
}
function loadHistory() {
  return run(async () => { history.value = await readHistory() }, '未能读取问答记录，请重试。')
}
watch(() => props.page, page => {
  error.value = ''; notice.value = ''
  if (page === '问答记录') loadHistory()
})
function ask(text, parent = null) {
  const question = text.trim()
  if (!question || busy.value) return
  const replyTo = parent ?? (turns.value[0]?.contextQuestion && ['东校区','西校区'].includes(question) ? turns.value[0].id : null)
  return run(async () => {
    const turn = { id: 'stream-' + Date.now(), text: question, answer: '', kind: 'ANSWERED', answeredAt: new Date().toISOString(), streaming: true, contextQuestion: null, evidence: null }
    turns.value.unshift(turn)
    let completed = false
    try {
      let received = false
      try {
        const answer = await askQuestionStream(question, replyTo, { onToken: piece => { received = true; turn.answer += piece } })
        const index = turns.value.findIndex(item => item.id === turn.id)
        if (index >= 0) turns.value.splice(index, 1, answer)
        completed = true
      } catch (streamFailure) {
        // 已开始输出内容时说明答复可能只剩一半，不能悄悄重发再换一份答案；直接提示核对。
        if (received) throw streamFailure
        const answer = await askQuestion(question, replyTo)
        const index = turns.value.findIndex(item => item.id === turn.id)
        if (index >= 0) turns.value.splice(index, 1, answer)
        completed = true
      }
      draft.value = ''
      if (props.page === '问答记录') emit('navigate','在线问答')
    } finally {
      if (!completed) {
        const index = turns.value.findIndex(item => item.id === turn.id)
        if (index >= 0) turns.value.splice(index, 1)
      }
    }
  }, '未能确认问答已保存，请到问答记录核对，或稍后重试。')
}
function vote(item, value) {
  return run(async () => {
    await saveFeedback(item.id, value)
    for (const turn of [...turns.value, ...history.value]) {
      if (turn.id === item.id) turn.feedback = value
    }
    notice.value = '反馈已保存。'
  }, '未能保存反馈，请重试。')
}
function saveDetail(item, detail) {
  return run(async () => {
    await saveFeedback(item.id, item.feedback, detail)
    for (const turn of [...turns.value, ...history.value]) {
      if (turn.id === item.id) turn.feedbackDetail = detail || null
    }
    notice.value = '补充说明已保存。'
  }, '未能保存补充说明，请重试。')
}
</script>

<template>
  <div v-if="page === '在线问答'" class="intro"><h1>今天想咨询什么？</h1><p>从挂失校园卡到申请在读证明，在这里查找办事指引。</p></div>
  <div v-else class="intro"><h1>问答记录</h1><p>查看你提过的问题、答复和当时引用的资料。</p></div>
  <p v-if="error" role="alert" class="alert">{{ error }} <button v-if="page === '问答记录'" class="link" @click="loadHistory">重新加载</button></p>
  <p v-if="notice" role="status">{{ notice }}</p>
  <template v-if="page === '在线问答'">
    <div class="chat-layout"><div class="chat-column"><form class="composer" @submit.prevent="ask(draft)">
      <label class="composer-label" for="question">向服务台提问</label>
      <textarea id="question" v-model="draft" :disabled="busy" maxlength="500" placeholder="例如：我的饭卡不见了，该怎么办？" @keydown.ctrl.enter.prevent="ask(draft)"></textarea>
      <div class="actions"><small>使用教学示例资料</small><button class="primary" :disabled="busy || !draft.trim()">发送问题</button></div>
    </form>
    <div aria-live="polite"><AnswerCard v-for="item in turns" :key="item.id" :item="item" :busy="busy" @choose="ask" @vote="vote" @detail="saveDetail" @transfer="emit('transfer',$event)" /></div>
    </div><section class="common"><h2>常见问题</h2><div class="grid">
      <button v-for="t in questions" :key="t.question" class="topic" :disabled="busy" @click="ask(t.question)">
        <b aria-hidden="true">{{ t.mark }}</b><span><small>{{ t.name }}</small><strong>{{ t.question }}</strong></span><em>↗</em>
      </button>
    </div></section></div>
  </template>
  <template v-else>
    <p v-if="busy && !history.length">正在读取记录…</p>
    <p v-else-if="!history.length && !error" class="empty">还没有问答记录。<button class="link" @click="emit('navigate','在线问答')">去提问 →</button></p>
    <AnswerCard v-for="item in history" :key="item.id" :item="item" :busy="busy" historical @choose="ask" @vote="vote" @detail="saveDetail" @transfer="emit('transfer',$event)" />
  </template>
</template>
