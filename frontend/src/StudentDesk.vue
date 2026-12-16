<script setup>
import { ref } from 'vue'

import { topics } from './modules/knowledge/module.js'
import { api } from './modules/platform/module.js'
import ChatPanel from './modules/chat/ChatPanel.vue'
import { createTicket, listTickets } from './modules/tickets/module.js'

defineProps({ student: Object })
const emit = defineEmits(['logout'])
const pages = ['在线问答', '问答记录', '人工咨询']
const page = ref(pages[0])
const summary = ref(''), department = ref('学生事务'), consent = ref(false)
const chatBusy = ref(false), tickets = ref([])
const busy = ref(false), error = ref(''), notice = ref('')

async function run(action) {
  if (busy.value) return
  busy.value = true
  error.value = ''; notice.value = ''
  try {

    await action()
  } catch { error.value = '服务暂时无法连接，请稍后重试。' }
  finally { busy.value = false }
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
    notice.value = '咨询已提交，可在下方查看受理状态。'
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
    <template v-if="page === pages[2]"><div class="intro"><h1>人工咨询</h1><p>选择承接部门并留下问题，可在本页查看自己的咨询单。</p></div>
      <form class="ticket" @submit.prevent="submitTicket"><label for="dept">承接部门</label><select id="dept" v-model="department"><option v-for="t in topics" :key="t.name">{{ t.name }}</option></select>
        <label for="summary">问题描述</label><textarea id="summary" v-model="summary" maxlength="500" required placeholder="请描述需要协助的事项"></textarea>
        <label class="check"><input v-model="consent" type="checkbox" required>同意将上述问题描述共享给所选部门</label><button class="primary" :disabled="busy || !consent || !summary.trim()">提交咨询</button></form>
      <p v-if="notice" role="status">{{ notice }}</p><section><h2>我的咨询单</h2><p v-if="!tickets.length && !busy && !error" class="empty">还没有提交咨询单。</p><article v-for="t in tickets" :key="t.id" class="reply"><small>{{ t.department }} · {{ t.status }}</small><h3>{{ t.text }}</h3><small>编号 {{ t.id }}</small></article></section></template>
  </main></div>
</template>
