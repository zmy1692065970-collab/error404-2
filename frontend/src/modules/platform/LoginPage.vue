<script setup>
import { computed, ref } from 'vue'
import library from '../../assets/library.jpg'
import { login, register, ssoLogin, staffLogin } from './module.js'

defineProps({ message: String })
const emit = defineEmits(['login', 'admin', 'home'])

const tab = ref('student')
const registerMode = ref(false)
const username = ref(''), password = ref(''), confirm = ref('')
const ticket = ref('')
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
  if (tab.value === 'sso') return { title: '统一身份认证', sub: '输入统一身份认证票据登录；该能力需要管理员在服务端配置统一认证验证地址。' }
  return registerMode.value
    ? { title: '注册学生账号', sub: '创建本项目的账号，保存你的问答和咨询记录。' }
    : { title: '学生登录', sub: '登录后，查看办事指引和你的咨询记录。' }
})
const actionText = computed(() => {
  if (pending.value) return '请稍候…'
  if (tab.value === 'staff') return '登录工作台'
  if (tab.value === 'sso') return '统一认证登录'
  return registerMode.value ? '注册并进入服务台' : '登录服务台'
})

function switchTab(next) {
  if (tab.value === next) return
  tab.value = next
  registerMode.value = false
  password.value = ''; confirm.value = ''; error.value = ''; visible.value = false; ticket.value = ''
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
  if (e.status === 503) return e.message || '统一身份认证服务暂不可用，请稍后重试。'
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
    const identity = tab.value === 'sso'
      ? await ssoLogin(ticket.value.trim())
      : tab.value === 'staff'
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
  <main class="login-page">
    <div class="login-shell">
      <aside class="login-aside" aria-label="校园事务服务台">
        <button type="button" class="back-home" @click="emit('home')">
          <span aria-hidden="true">←</span> 返回首页
        </button>

        <div class="aside-brand">
          <span class="mark" aria-hidden="true"><i></i><i></i><i></i></span>
          <span>校园事务<small>服务台</small></span>
        </div>

        <figure class="aside-photo">
          <img :src="library" alt="校园图书馆" loading="lazy">
          <figcaption>教学模拟 · 办事指引 / 在线问答 / 人工咨询</figcaption>
        </figure>

        <h1>校园事务服务台<span>。</span></h1>
        <p class="aside-sub">先查已审核发布的办事资料，再给出带来源与版本的指引；没有可靠依据就明确说明。</p>

        <ul class="aside-points">
          <li>回答带来源、版本与适用范围</li>
          <li>无依据不编造，提供人工入口</li>
          <li>角色与部门范围在服务端校验</li>
        </ul>
      </aside>

      <section class="login-main">
        <form class="auth-form" @submit.prevent="submit">
          <div class="role-tabs" role="tablist" aria-label="登录类型">
            <button type="button" role="tab" :aria-selected="tab === 'student'" :class="{ active: tab === 'student' }" @click="switchTab('student')">学生登录</button>
            <button type="button" role="tab" :aria-selected="tab === 'staff'" :class="{ active: tab === 'staff' }" @click="switchTab('staff')">工作人员登录</button>
            <button type="button" role="tab" :aria-selected="tab === 'sso'" :class="{ active: tab === 'sso' }" @click="switchTab('sso')">统一认证</button>
          </div>

          <div class="auth-heading">
            <h2>{{ heading.title }}</h2>
            <p>{{ heading.sub }}</p>
          </div>

          <template v-if="tab === 'sso'">
            <label for="sso-ticket">统一身份认证票据</label>
            <input id="sso-ticket" v-model="ticket" required autocomplete="off" spellcheck="false" maxlength="512" placeholder="粘贴统一身份认证票据">
            <p class="sso-hint">该入口由管理员配置 <code>campus.sso.verify-url</code> 后启用；未配置时会明确提示不可用，不会默认放行。</p>
          </template>
          <template v-else>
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
          </template>

          <p v-if="error || message" class="alert" role="alert">{{ error || message }}</p>

          <button class="primary auth-action" :disabled="pending">
            {{ actionText }}<span aria-hidden="true">→</span>
          </button>

          <p v-if="tab === 'student'" class="switch">
            {{ registerMode ? '已经有账号？' : '第一次使用？' }}
            <button type="button" class="link" :disabled="pending" @click="changeMode">{{ registerMode ? '返回登录' : '注册学生账号' }}</button>
          </p>
          <p v-else-if="tab === 'staff'" class="switch">
            想以学生身份登录？
            <button type="button" class="link" :disabled="pending" @click="switchTab('student')">返回学生登录</button>
          </p>

          <div v-if="tab !== 'sso'" class="demo-panel" aria-label="演示账号">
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
    </div>
  </main>
</template>

<style scoped>
.login-page { min-height: 100svh; display: grid; place-items: center; padding: clamp(16px, 3vw, 42px); background: linear-gradient(135deg, #eef4ff 0%, #f6f8fd 50%, #f1f6fb 100%); }
.login-shell { width: min(1080px, 100%); display: grid; grid-template-columns: minmax(0, .92fr) minmax(0, 1.08fr); background: #ffffff; border: 1px solid #e3ebf7; border-radius: 20px; overflow: hidden; box-shadow: 0 28px 70px #2b4a7a24; }

.login-aside { padding: clamp(22px, 3vw, 36px); background: linear-gradient(165deg, #f4f8ff 0%, #e9f1fd 55%, #eef4ff 100%); display: flex; flex-direction: column; align-items: flex-start; gap: 14px; position: relative; }
.back-home { border: 1px solid #d3e0f4; background: #ffffffb3; color: #3c4f76; border-radius: 999px; padding: 5px 12px; font-size: .78rem; }
.back-home:hover { border-color: #9cb8f5; color: #3b6ef5; }
.aside-brand { display: inline-flex; align-items: center; gap: 9px; font-weight: 700; color: #1c2b4a; letter-spacing: .02em; margin-top: 4px; }
.aside-brand small { font-weight: 500; font-size: .74rem; color: #6b7c99; margin-left: 5px; }
.mark { display: inline-flex; align-items: flex-end; gap: 3px; width: 24px; height: 23px; color: #3b6ef5; }
.mark i { width: 5px; height: 16px; background: currentColor; border-radius: 2px; }
.mark i:nth-child(2) { height: 22px; }
.mark i:last-child { height: 18px; transform: rotate(-14deg); transform-origin: bottom; }

.aside-photo { position: relative; margin: 2px 0 2px; width: 100%; border-radius: 14px; overflow: hidden; border: 1px solid #dbe6f7; box-shadow: 0 12px 26px #2b4a7a1c; }
.aside-photo img { display: block; width: 100%; height: clamp(120px, 16vw, 170px); object-fit: cover; object-position: 50% 42%; }
.aside-photo figcaption { position: absolute; left: 10px; bottom: 9px; background: #ffffffd9; color: #3c4f76; font-size: .72rem; border-radius: 999px; padding: 3px 10px; backdrop-filter: blur(4px); }

.login-aside h1 { font: 700 clamp(1.55rem, 2.2vw, 2.05rem)/1.3 var(--serif); color: #16233f; }
.login-aside h1 span { color: #f97316; }
.aside-sub { color: #55658a; font-size: .86rem; line-height: 1.75; }
.aside-points { list-style: none; padding: 0; margin: 2px 0 0; display: grid; gap: 7px; }
.aside-points li { position: relative; padding-left: 18px; color: #3c4f76; font-size: .82rem; }
.aside-points li::before { content: ''; position: absolute; left: 0; top: .52em; width: 7px; height: 7px; border-radius: 50%; background: linear-gradient(135deg, #3b6ef5, #7b5cf0); }

.login-main { padding: clamp(26px, 4vw, 46px) clamp(22px, 4vw, 50px); display: flex; align-items: center; }
.auth-form { width: 100%; max-width: 400px; margin: 0 auto; }
.role-tabs { display: inline-flex; gap: 4px; padding: 4px; border-radius: 999px; background: #eef2f9; margin-bottom: 6px; }
.role-tabs button { border: 0; background: transparent; border-radius: 999px; padding: 7px 16px; font-size: .86rem; font-weight: 600; color: #5c6a85; }
.role-tabs button.active { background: linear-gradient(135deg, #3b6ef5, #5b86f7); color: #fff; box-shadow: 0 5px 14px #3b6ef53d; }

.auth-heading { position: relative; padding-top: 16px; margin: 14px 0 22px; }
.auth-heading::before { content: ''; position: absolute; left: 0; top: 0; width: 30px; height: 4px; border-radius: 2px; background: linear-gradient(90deg, #3b6ef5, #7b5cf0); }
.auth-heading h2 { font: 700 clamp(1.7rem, 2.6vw, 2.3rem)/1.25 var(--serif); color: #16233f; }
.auth-heading p { margin-top: 8px; color: #6b7c99; font-size: .88rem; }

.auth-form label { display: block; font-size: .85rem; font-weight: 600; margin: 14px 0 5px; color: #33446a; }
.auth-form input { width: 100%; border: 1px solid #cfdaeb; border-radius: 8px; background: #fbfcff; color: #1c2b4a; padding: 11px 13px; font-size: .94rem; transition: border-color .15s, box-shadow .15s, background .15s; }
.auth-form input:focus { outline: none; border-color: #6b95fb; background: #fff; box-shadow: 0 0 0 3px #3b6ef524; }
.password-field { position: relative; }
.password-field input { padding-right: 60px; }
.password-field button { position: absolute; right: 9px; top: 50%; transform: translateY(-50%); border: 0; background: transparent; color: #4a5f86; font-size: .82rem; padding: 4px 6px; }
.password-field button:hover { color: #3b6ef5; }

.alert { color: #b42318; background: #fdf3f2; border: 1px solid #f3c2bc; border-radius: 8px; padding: 8px 11px; font-size: .86rem; margin: 12px 0 0; }
.auth-action { width: 100%; margin-top: 18px; display: flex; justify-content: space-between; align-items: center; padding: 12px 18px; border-radius: 9px; background: linear-gradient(135deg, #3b6ef5, #5b86f7); color: #fff; font-weight: 650; box-shadow: 0 10px 22px #3b6ef53d; }
.auth-action:hover:enabled { filter: brightness(1.05); transform: translateY(-1px); }
.switch { display: flex; align-items: center; gap: 6px; margin-top: 14px; font-size: .87rem; color: #6b7c99; }
.link { color: #3b6ef5; background: transparent; border: 0; padding: 2px 0; font-weight: 650; }

.demo-panel { margin-top: 16px; border: 1px dashed #d5e0f2; border-radius: 10px; padding: 10px 12px; background: #f8fbff; }
.demo-title { font-size: .74rem; color: #7c8aa6; letter-spacing: .02em; margin-bottom: 7px; }
.demo-list { display: grid; gap: 6px; max-height: 168px; overflow: auto; }
.demo-list button { display: flex; flex-direction: column; align-items: flex-start; gap: 1px; text-align: left; border: 1px solid #e2eaf7; background: #fff; border-radius: 8px; padding: 6px 10px; transition: border-color .15s, background .15s; }
.demo-list button:hover:enabled { border-color: #9cb8f5; background: #f4f8ff; }
.demo-list b { font-size: .8rem; font-weight: 650; color: #1c2b4a; }
.demo-list span { font-size: .72rem; color: #7c8aa6; font-family: ui-monospace, Consolas, monospace; }
.ops-link { border-top: 1px dashed #dce5f2; padding-top: 12px; margin-top: 14px; justify-content: space-between; }
.sso-hint { margin: 10px 0 0; color: #6b7c99; font-size: .82rem; line-height: 1.7; }
.sso-hint code { background: #eef3fc; border-radius: 4px; padding: 1px 6px; font-size: .78rem; }

@media (max-width: 860px) {
  .login-shell { grid-template-columns: 1fr; }
  .login-aside { gap: 10px; padding: 18px 18px 16px; }
  .aside-photo img { height: 130px; }
  .aside-sub, .aside-points { display: none; }
  .login-aside h1 { font-size: 1.35rem; }
  .login-main { padding: 20px 18px 26px; }
  .back-home { position: absolute; right: 14px; top: 14px; }
}
@media (max-width: 420px) {
  .role-tabs { width: 100%; }
  .role-tabs button { flex: 1; padding: 7px 6px; font-size: .8rem; }
  .auth-form input { font-size: 16px; }
}
</style>
