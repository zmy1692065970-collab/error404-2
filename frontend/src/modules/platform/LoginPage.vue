<script setup>
import { ref } from 'vue'
import { api } from './module.js'

defineProps({ message: String })
const emit = defineEmits(['login', 'admin'])
const register = ref(false), username = ref(''), password = ref(''), confirm = ref('')
const visible = ref(false), pending = ref(false), error = ref('')
function changeMode() {
  register.value = !register.value
  password.value = ''; confirm.value = ''; visible.value = false; error.value = ''
}
async function submit() {
  if (pending.value) return
  if (register.value && password.value !== confirm.value) { error.value = '两次输入的密码不一致。'; return }
  pending.value = true; error.value = ''
  try {
    const account = await api(register.value ? 'auth/register' : 'auth/login', { username: username.value.trim(), password: password.value })
    emit('login', account)
  } catch (e) {
    error.value = ({ 401: '账号或密码不正确。', 409: '这个账号已经注册，请直接登录或更换账号。', 400: '请检查账号和密码格式。' })[e.status] || '暂时无法连接，请稍后再试。'
  } finally { pending.value = false }
}
</script>

<template>
  <main class="access">
    <section class="library" aria-label="校园事务服务台">
      <div class="library-brand"><span class="mark" aria-hidden="true"><i></i><i></i><i></i></span>学生服务</div>
      <div class="library-title"><h1>校园事务<br>服务台<span>。</span></h1><p>办事指引<span>／</span>在线问答<span>／</span>人工咨询</p></div>
    </section>
    <section class="entrance"><form class="auth-form" @submit.prevent="submit">
      <div class="auth-heading"><h2>{{ register ? '注册学生账号' : '学生登录' }}</h2>
        <p>{{ register ? '创建本项目的账号，保存你的问答和咨询记录。' : '登录后，查看办事指引和你的咨询记录。' }}</p></div>
      <label for="username">学生账号</label>
      <input id="username" v-model="username" autocomplete="username" autocapitalize="none" spellcheck="false" required :pattern="register ? '[A-Za-z0-9_]{4,24}' : undefined" maxlength="24" :placeholder="register ? '4–24 位字母、数字或下划线' : '输入学生账号'">
      <label for="password">密码</label><div class="password-field"><input id="password" v-model="password" :type="visible ? 'text' : 'password'" :autocomplete="register ? 'new-password' : 'current-password'" required :minlength="register ? 8 : 1" maxlength="128" :placeholder="register ? '至少 8 位字符' : '输入密码'"><button type="button" :aria-pressed="visible" @click="visible = !visible">{{ visible ? '隐藏' : '显示' }}</button></div>
      <template v-if="register"><label for="confirm">确认密码</label><input id="confirm" v-model="confirm" type="password" required autocomplete="new-password" placeholder="再次输入密码"></template>
      <p v-if="error || message" class="alert" role="alert">{{ error || message }}</p>
      <button class="primary auth-action" :disabled="pending">{{ pending ? '请稍候…' : register ? '注册并进入服务台' : '登录服务台' }}<span aria-hidden="true">→</span></button>
      <p class="switch">{{ register ? '已经有账号？' : '第一次使用？' }}<button type="button" class="link" :disabled="pending" @click="changeMode">{{ register ? '返回登录' : '注册学生账号' }}</button></p>
      <p class="switch ops-link">知识运营与审核发布<button type="button" class="link" :disabled="pending" @click="emit('admin')">进入知识运营台</button></p>
    </form></section>
  </main>
</template>
