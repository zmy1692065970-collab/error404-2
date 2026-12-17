<script setup>
import { ref, onMounted, onUnmounted } from 'vue'
import HomePage from './modules/platform/HomePage.vue'
import LoginPage from './modules/platform/LoginPage.vue'
import StaffHome from './modules/platform/StaffHome.vue'
import AdminConsole from './modules/platform/AdminConsole.vue'
import StudentDesk from './StudentDesk.vue'
import AdminKnowledge from './modules/knowledge/AdminKnowledge.vue'
import { api } from './modules/platform/module.js'

const account = ref(null), pending = ref(true), message = ref(''), view = ref('home')

function setHash(hash) {
  try {
    const url = hash ? '#' + hash : window.location.pathname + window.location.search
    window.history.replaceState(null, '', url)
  } catch { /* 仅用于刷新后回到同一视图，失败不影响功能 */ }
}

/** 按服务端返回的身份决定界面：学生进服务台，知识维护进运营台，客服/管理员进各自工作台。 */
function apply(identity) {
  message.value = ''
  account.value = identity || null
  if (!identity) { view.value = 'home'; setHash(''); return }
  setHash('')
  if (identity.kind === 'STUDENT') view.value = 'desk'
  else if (identity.role === 'STAFF') view.value = 'admin'
  else if (identity.role === 'ADMIN') view.value = 'console'
  else view.value = 'staff'
}

async function restore() {
  try {
    apply(await api('auth/me'))
  } catch (error) {
    if (error.status !== 401) message.value = '暂时无法连接服务，请稍后重试。'
    // 未登录时允许直接打开登录页（刷新登录页不会跳回首页）
    const wantsLogin = window.location.hash === '#/login'
    view.value = wantsLogin ? 'login' : 'home'
    setHash(wantsLogin ? '/login' : '')
  } finally {
    pending.value = false
  }
}

function expired() {
  account.value = null
  view.value = 'login'
  setHash('/login')
  message.value = '登录已过期，请重新登录。'
}

function openLogin() {
  message.value = ''
  view.value = 'login'
  setHash('/login')
}
function openAdmin() {
  message.value = ''
  view.value = 'admin'
  setHash('')
}
function backHome() {
  message.value = ''
  view.value = 'home'
  setHash('')
}

async function clearSession() {
  try { await api('auth/logout', {}) } catch { /* 会话已失效也直接回首页 */ }
  apply(null)
}

onMounted(() => {
  window.addEventListener('session-expired', expired)
  restore()
})
onUnmounted(() => window.removeEventListener('session-expired', expired))
</script>

<template>
  <p v-if="pending" class="loading" role="status">正在打开服务台…</p>
  <template v-else>
    <HomePage v-if="view === 'home'" @login="openLogin" @admin="openAdmin" />
    <LoginPage v-else-if="view === 'login'" :message="message" @login="apply" @admin="openAdmin" @home="backHome" />
    <AdminKnowledge v-else-if="view === 'admin'" @identity="apply" @close="clearSession" />
    <AdminConsole v-else-if="view === 'console' && account" :identity="account" @logout="clearSession" @back="clearSession" />
    <StaffHome v-else-if="view === 'staff' && account" :identity="account" @logout="clearSession" @back="clearSession" />
    <StudentDesk v-else-if="account" :key="account.username" :student="account" @logout="apply(null)" />
    <HomePage v-else @login="openLogin" @admin="openAdmin" />
  </template>
</template>
