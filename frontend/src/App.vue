<script setup>
import { ref, onMounted, onUnmounted } from 'vue'
import LoginPage from './modules/platform/LoginPage.vue'
import StudentDesk from './StudentDesk.vue'
import AdminKnowledge from './modules/knowledge/AdminKnowledge.vue'
import { api } from './modules/platform/module.js'

const student = ref(null), pending = ref(true), message = ref(''), view = ref('desk')
async function restore() {
  try { student.value = await api('auth/me') }
  catch (error) { if (error.status !== 401) message.value = '暂时无法连接服务，请稍后重试。' }
  finally { pending.value = false }
}
function expired() { student.value = null; message.value = '登录已过期，请重新登录。' }
function enter(account) { student.value = account; message.value = '' }
onMounted(() => { window.addEventListener('session-expired', expired); restore() })
onUnmounted(() => window.removeEventListener('session-expired', expired))
</script>

<template>
  <AdminKnowledge v-if="view === 'admin'" @close="view = 'desk'" />
  <template v-else>
    <p v-if="pending" class="loading" role="status">正在打开服务台…</p>
    <StudentDesk v-else-if="student" :key="student.username" :student="student" @logout="enter(null)" />
    <LoginPage v-else :message="message" @login="enter" @admin="view = 'admin'" />
  </template>
</template>
