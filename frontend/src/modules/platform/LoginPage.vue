<script setup>
import { computed, ref } from 'vue'
import { login, register, staffLogin } from './module.js'

defineProps({ message: String })
const emit = defineEmits(['login', 'admin'])

const tab = ref('student')
const registerMode = ref(false)
const username = ref(''), password = ref(''), confirm = ref('')
const visible = ref(false), pending = ref(false), error = ref('')

const STUDENT_DEMO = { username: 'studemo1', password: 'pass1234', name: '学生演示账号', role: '学生' }
const STAFF_ACCOUNTS = [
  { username: 'staff01', password: 'staff123', name: '林编辑', role: '知识维护' },
  { username: 'staff02', password: 'staff123', name: '王审核', role: '知识维护' },
  { username: 'agent01', password: 'staff123', name: '客服·教务', role: '人工客服' },
  { username: 'agent02', password: 'staff123', name: '客服·后勤', role: '人工客服' },
  { username: 'admin01', password: 'staff123', name: '系统管理员', role: '系统管理员' }
]

const heading = computed(() => {
  if (tab.value === 'staff') return { title: '工作人员登录', sub: '知识维护、人工客服与系统管理员共用入口，登录后按角色进入对应工作台。' }
  return registerMode.value
    ? { title: '注册学生账号', sub: '创建本项目的账号，保存你的问答和咨询记录。' }
    : { title: '学生登录', sub: '登录后，查看办事指引和你的咨询记录。' }
})
const actionText = computed(() => {
  if (pending.value) return '请稍候…'
  if (tab.value === 'staff') return '登录工作台'
  return registerMode.value ? '注册并进入服务台' : '登录服务台'
})

function switchTab(next) {
  if (tab.value === next) return
  tab.value = next
  registerMode.value = false
  password.value = ''; confirm.value = ''; error.value = ''; visible.value = false
}
function changeMode() {
  registerMode.value = !registerMode.value
  password.value = ''; confirm.value = ''; visible.value = false; error.value = ''
}
function fill(account) {
  tab.value = account === STUDENT_DEMO ? 'student' : 'staff'
  registerMode.value = false
  username.value = account.username
  password.value = account.password
  error.value = ''
}
function describeError(e) {
  if (e.status === 0) return '无法连接服务，请确认后端已启动。'
  if (e.status === 401) return tab.value === 'staff' ? '账号或密码不正确，或账号已停用。' : '账号或密码不正确。'
  if (e.status === 409) return '这个账号已经注册，请直接登录或更换账号。'
  if (e.status === 403) return '当前身份不能执行该操作。'
  if (e.status === 400 || e.status === 422) return '请检查账号和密码格式。'
  return e.message || '请求失败，请稍后重试。'
}
async function submit() {
  if (pending.value) return
  if (registerMode.value && password.value !== confirm.value) { error.value = '两次输入的密码不一致。'; return }
  pending.value = true; error.value = ''
  try {
    const identity = tab.value === 'staff'
      ? await staffLogin(username.value.trim(), password.value)
      : registerMode.value
        ? await register(username.value.trim(), password.value)
        : await login(username.value.trim(), password.value)
    emit('login', identity)
  } catch (e) {
    error.value = describeError(e)
  } finally {
    pending.value = false
  }
}
</script>

<template>
  <main class="access">
    <section class="library" aria-label="校园事务服务台">
      <div class="library-brand"><span class="mark" aria-hidden="true"><i></i><i></i><i></i></span>学生服务</div>
      <div class="library-title">
        <h1>校园事务<br>服务台<span>。</span></h1>
        <p>办事指引<span>／</span>在线问答<span>／</span>人工咨询</p>
      </div>
      <ul class="library-points" aria-label="平台特性">
        <li>回答带来源与版本</li>
        <li>无依据明确说明</li>
        <li>权限按角色与部门校验</li>
      </ul>
    </section>

    <section class="entrance">
      <form class="auth-form" @submit.prevent="submit">
        <div class="role-tabs" role="tablist" aria-label="登录类型">
          <button type="button" role="tab" :aria-selected="tab === 'student'" :class="{ active: tab === 'student' }" @click="switchTab('student')">学生登录</button>
          <button type="button" role="tab" :aria-selected="tab === 'staff'" :class="{ active: tab === 'staff' }" @click="switchTab('staff')">工作人员登录</button>
        </div>

        <div class="auth-heading">
          <h2>{{ heading.title }}</h2>
          <p>{{ heading.sub }}</p>
        </div>

        <label for="username">{{ tab === 'staff' ? '工作人员账号' : '学生账号' }}</label>
        <input
          id="username" v-model="username" autocomplete="username" autocapitalize="none" spellcheck="false" required
          :pattern="tab === 'student' && registerMode ? '[A-Za-z0-9_]{4,24}' : undefined"
          maxlength="24"
          :placeholder="tab === 'staff' ? '输入工作人员账号，例如 staff01' : registerMode ? '4–24 位字母、数字或下划线' : '输入学生账号'"
        >

        <label for="password">密码</label>
        <div class="password-field">
          <input
            id="password" v-model="password" :type="visible ? 'text' : 'password'"
            :autocomplete="registerMode ? 'new-password' : 'current-password'" required
            :minlength="tab === 'student' && registerMode ? 8 : 1" maxlength="128"
            :placeholder="tab === 'student' && registerMode ? '至少 8 位字符' : '输入密码'"
          >
          <button type="button" :aria-pressed="visible" @click="visible = !visible">{{ visible ? '隐藏' : '显示' }}</button>
        </div>

        <template v-if="tab === 'student' && registerMode">
          <label for="confirm">确认密码</label>
          <input id="confirm" v-model="confirm" type="password" required autocomplete="new-password" placeholder="再次输入密码">
        </template>

        <p v-if="error || message" class="alert" role="alert">{{ error || message }}</p>

        <button class="primary auth-action" :disabled="pending">
          {{ actionText }}<span aria-hidden="true">→</span>
        </button>

        <p v-if="tab === 'student'" class="switch">
          {{ registerMode ? '已经有账号？' : '第一次使用？' }}
          <button type="button" class="link" :disabled="pending" @click="changeMode">{{ registerMode ? '返回登录' : '注册学生账号' }}</button>
        </p>
        <p v-else class="switch">
          想以学生身份登录？
          <button type="button" class="link" :disabled="pending" @click="switchTab('student')">返回学生登录</button>
        </p>

        <div class="demo-panel" aria-label="演示账号">
          <p class="demo-title">演示账号（本地演示，口令仅用于合成数据）</p>
          <div v-if="tab === 'student'" class="demo-list">
            <button type="button" :disabled="pending" @click="fill(STUDENT_DEMO)">
              <b>{{ STUDENT_DEMO.name }}</b><span>{{ STUDENT_DEMO.username }} / {{ STUDENT_DEMO.password }}</span>
            </button>
          </div>
          <div v-else class="demo-list">
            <button v-for="account in STAFF_ACCOUNTS" :key="account.username" type="button" :disabled="pending" @click="fill(account)">
              <b>{{ account.name }}</b><span>{{ account.role }} · {{ account.username }} / {{ account.password }}</span>
            </button>
          </div>
        </div>

        <p v-if="tab === 'student'" class="switch ops-link">
          知识运营与审核发布
          <button type="button" class="link" :disabled="pending" @click="emit('admin')">进入知识运营台</button>
        </p>
      </form>
    </section>
  </main>
</template>

<style scoped>
.role-tabs { display: inline-flex; gap: 4px; padding: 4px; border-radius: 999px; background: #ece9e1; margin-bottom: 4px; }
.role-tabs button { border: 0; background: transparent; border-radius: 999px; padding: 7px 16px; font-size: .86rem; font-weight: 600; color: #5c6a73; }
.role-tabs button.active { background: var(--navy); color: #fff; box-shadow: 0 4px 12px #1d344733; }
.library-points { list-style: none; display: flex; flex-wrap: wrap; gap: 8px; padding: 0; margin: 0; align-self: flex-start; }
.library-points li { border: 1px solid #ffffff4d; background: #ffffff17; border-radius: 999px; padding: 5px 13px; font-size: .78rem; letter-spacing: .04em; backdrop-filter: blur(2px); }
.auth-form input { transition: border-color .15s, box-shadow .15s; }
.auth-form input:focus { border-color: #8b6b4f; box-shadow: 0 0 0 3px #cc89542e; }
.auth-action { background: linear-gradient(135deg, #1d3447, #2d4a5f); box-shadow: 0 8px 18px #1d344733; transition: transform .12s, box-shadow .15s; }
.auth-action:hover:enabled { transform: translateY(-1px); box-shadow: 0 12px 22px #1d344740; }
.demo-panel { margin-top: 16px; border: 1px dashed #cfd6d6; border-radius: 10px; padding: 11px 12px; background: #fbfaf6; }
.demo-title { font-size: .76rem; color: #6c7880; letter-spacing: .03em; margin-bottom: 8px; }
.demo-list { display: grid; gap: 6px; }
.demo-list button { display: flex; flex-direction: column; align-items: flex-start; gap: 1px; text-align: left; border: 1px solid #dfe5e5; background: #fff; border-radius: 8px; padding: 7px 10px; transition: border-color .15s, background .15s; }
.demo-list button:hover:enabled { border-color: var(--accent); background: #fdf8f4; }
.demo-list b { font-size: .82rem; font-weight: 650; color: var(--ink); }
.demo-list span { font-size: .74rem; color: var(--muted); font-family: ui-monospace, Consolas, monospace; }
@media (max-width: 680px) { .role-tabs { width: 100%; justify-content: center; } .role-tabs button { flex: 1; } }
</style>
