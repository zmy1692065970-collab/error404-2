<script setup>
import { onMounted, ref } from 'vue'

const modules = Object.values(import.meta.glob('./modules/*/module.js', { eager: true, import: 'default' }))
  .sort((a, b) => a.order - b.order)
const state = ref('checking')
const labels = { checking: '正在检查连接', ready: '已连接后端和 H2', offline: '连接失败，请检查后端和数据库' }

async function checkConnection() {
  state.value = 'checking'
  try {
    const response = await fetch('/api/v1/health', { cache: 'no-store', signal: AbortSignal.timeout(6000) })
    const result = await response.json()
    state.value = response.ok && result.database === 'UP' ? 'ready' : 'offline'
  } catch {
    state.value = 'offline'
  }
}
onMounted(checkConnection)
</script>

<template>
  <main>
    <header><strong>校园事务问答智能客服系统</strong><span>开发环境</span></header>
    <h1>项目工作台</h1>
    <section aria-labelledby="connection">
      <h2 id="connection">环境连接</h2>
      <div class="status"><p role="status"><i :class="state"></i>{{ labels[state] }}</p>
        <button :disabled="state === 'checking'" @click="checkConnection">重新检查</button></div>
    </section>
    <section aria-labelledby="modules"><h2 id="modules">四人协作模块</h2>
      <div class="grid"><article v-for="item in modules" :key="item.name">
        <small>{{ item.owner }} · 业务待开发</small><h3>{{ item.name }}</h3><p>{{ item.task }}</p>
      </article></div>
    </section>
  </main>
</template>
