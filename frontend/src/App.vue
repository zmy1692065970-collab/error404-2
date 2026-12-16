<script setup>
import { ref, onMounted, onUnmounted } from 'vue'
import LoginPage from './modules/platform/LoginPage.vue'
import StaffHome from './modules/platform/StaffHome.vue'
import StudentDesk from './StudentDesk.vue'
import AdminKnowledge from './modules/knowledge/AdminKnowledge.vue'
import { api } from './modules/platform/module.js'

const account = ref(null), pending = ref(true), message = ref(''), view = ref('desk')

/** 按服务端返回的身份决定界面：学生进服务台，知识维护进运营台，客服/管理员进各自工作台。 */
function apply(identity) {
  message.value = ''
  account.value = identity || null
  if (!identity) { view.value = 'desk'; return }
  if (identity.kind === 'STUDENT') view.value = 'desk'
  else if (identity.role === 'STAFF') view.value = 'admin'
  else view.value = 'staff'
}

async function restore() {
  try {
    apply(await api('auth/me'))
  } catch (error) {
    if (error.status !== 401) message.value = '暂时无法连接服务，请稍后重试。'
  } finally {
    pending.value = false
  }
}

function expired() {
  account.value = null
  view.value = 'desk'
  message.value = '登录已过期，请重新登录。'
}

async function clearSession() {
  try { await api('auth/logout', {}) } catch { /* 会话已失效也直接回登录页 */ }
  apply(null)
}

onMounted(() => {
  window.addEventListener('session-expired', expired)
  restore()
})
onUnmounted(() => window.removeEventListener('session-expired', expired))
</script>

<template>
  <AdminKnowledge v-if="view === 'admin'" @identity="apply" @close="clearSession" />
  <StaffHome v-else-if="view === 'staff' && account" :identity="account" @logout="clearSession" @back="clearSession" />
  <template v-else>
    <p v-if="pending" class="loading" role="status">正在打开服务台…</p>
    <StudentDesk v-else-if="account" :key="account.username" :student="account" @logout="apply(null)" />
    <LoginPage v-else :message="message" @login="apply" @admin="view = 'admin'" />
  </template>
</template>
