<script setup>
import { computed, ref } from 'vue'

import { topics } from './modules/knowledge/module.js'
import { api } from './modules/platform/module.js'
import { askQuestion, readHistory } from './modules/chat/module.js'
import { createTicket, listTickets } from './modules/tickets/module.js'

const pages = ['在线问答', '问答记录', '人工咨询']
const page = ref(pages[0])
const draft = ref(''), summary = ref(''), department = ref('学生事务'), consent = ref(false)
const answer = ref(null), history = ref([]), tickets = ref([])
const busy = ref(false), error = ref(''), notice = ref('')
const validQuestion = computed(() => draft.value.trim().length > 0)

async function run(action) {
  if (busy.value) return
  busy.value = true
  error.value = ''; notice.value = ''
  try {
    await api('demo-session', {})
    await action()
  } catch { error.value = '服务暂时无法连接，请稍后重试。' }
  finally { busy.value = false }
}
function navigate(next) {
  if (busy.value) return
  page.value = next; notice.value = ''; error.value = ''
  if (next === '问答记录') run(async () => { history.value = await readHistory() })
  if (next === '人工咨询') run(async () => { tickets.value = await listTickets() })
}
function ask(text) {
  if (!text.trim()) return
  draft.value = text
  run(async () => {
    answer.value = await askQuestion(text.trim())
    draft.value = ''
  })
}
function transfer(question) {
  summary.value = question; consent.value = false
  navigate('人工咨询')
}
function submitTicket() {
  run(async () => {
    const created = await createTicket({ text: summary.value.trim(), department: department.value, consent: consent.value })
    tickets.value.unshift(created); summary.value = ''; consent.value = false
    notice.value = '咨询已提交，可在下方查看受理状态。'
  })
}
</script>

<template>
  <header><div class="bar"><a href="#" @click.prevent="navigate(pages[0])" class="brand"><b aria-hidden="true">问</b>校园事务服务台</a><span class="identity"><i></i>演示学生</span></div></header>
  <main>
    <nav aria-label="学生服务"><button v-for="p in pages" :key="p" :aria-current="page === p ? 'page' : undefined" :disabled="busy" @click="navigate(p)">{{ p }}</button></nav>
    <p v-if="error" role="alert" class="alert">{{ error }} <button v-if="page !== pages[0]" @click="navigate(page)">重新加载</button></p>
    <template v-if="page === pages[0]">
      <div class="intro"><h1>有什么校园事务想问？</h1><p>输入你的问题，或从下方常见问题开始。</p></div>
      <form class="composer" @submit.prevent="ask(draft)"><label class="sr" for="question">你的问题</label>
        <textarea id="question" v-model="draft" :disabled="busy" maxlength="500" placeholder="例如：校园卡丢了怎么办？" @keydown.ctrl.enter.prevent="ask(draft)"></textarea>
        <div class="actions"><small>使用教学示例资料</small><button class="primary" :disabled="busy || !validQuestion">{{ busy ? '查询中…' : '发送问题' }}</button></div>
      </form>
      <section v-if="answer" class="reply" aria-live="polite"><small>本次问答</small><h2>{{ answer.text }}</h2><p>{{ answer.answer }}</p>
        <p v-if="answer.source" class="source">来源 · {{ answer.source }}</p><button v-else class="link" :disabled="busy" @click="transfer(answer.text)">转人工咨询 →</button></section>
      <section><h2>常见问题</h2><div class="grid"><button class="topic" v-for="t in topics" :key="t.name" :disabled="busy" @click="ask(t.question)"><b aria-hidden="true">{{ t.mark }}</b><span><small>{{ t.name }}</small><strong>{{ t.question }}</strong></span><em>↗</em></button></div></section>
    </template>
    <template v-else-if="page === pages[1]"><div class="intro"><h1>问答记录</h1><p>查看当前演示会话中提过的问题和答复。</p></div>
      <p v-if="busy">正在读取记录…</p><p v-else-if="!history.length && !error" class="empty">还没有问答记录。<button class="link" @click="navigate(pages[0])">去提问 →</button></p>
      <article v-for="(item, index) in history" :key="index" class="reply"><h2>{{ item.text }}</h2><p>{{ item.answer }}</p><small v-if="item.source">来源 · {{ item.source }}</small><button v-else class="link" @click="transfer(item.text)">转人工咨询 →</button></article></template>
    <template v-else><div class="intro"><h1>人工咨询</h1><p>选择承接部门并留下问题，可在本页查看演示咨询单。</p></div>
      <form class="ticket" @submit.prevent="submitTicket"><label for="dept">承接部门</label><select id="dept" v-model="department"><option v-for="t in topics" :key="t.name">{{ t.name }}</option></select>
        <label for="summary">问题描述</label><textarea id="summary" v-model="summary" maxlength="500" required placeholder="请描述需要协助的事项"></textarea>
        <label class="check"><input v-model="consent" type="checkbox" required>同意将上述问题描述共享给所选部门</label><button class="primary" :disabled="busy || !consent || !summary.trim()">提交咨询</button></form>
      <p v-if="notice" role="status">{{ notice }}</p><section><h2>我的咨询单</h2><p v-if="!tickets.length && !busy && !error" class="empty">还没有提交咨询单。</p><article v-for="t in tickets" :key="t.id" class="reply"><small>{{ t.department }} · {{ t.status }}</small><h3>{{ t.text }}</h3><small>编号 {{ t.id }}</small></article></section></template>
  </main>
</template>
