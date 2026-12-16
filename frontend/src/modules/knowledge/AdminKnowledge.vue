<script setup>
import { ref, computed, onMounted } from 'vue'
import { admin, categories } from './module.js'

const emit = defineEmits(['close', 'identity'])
const session = ref(null)
const identity = computed(() => session.value || { user: '', role: 'STAFF' })
const roleName = { STAFF: '知识维护' }
const ACCOUNTS = [
  { username: 'staff01', password: 'staff123', name: '林编辑', role: 'STAFF' },
  { username: 'staff02', password: 'staff123', name: '王审核', role: 'STAFF' }
]
const loginName = ref('')
const loginPass = ref('')
const loginError = ref('')
const signing = ref(false)

async function signIn() {
  loginError.value = ''
  if (!loginName.value.trim() || !loginPass.value) { loginError.value = '请填写账号和密码。'; return }
  signing.value = true
  try {
    const found = await admin.login(loginName.value.trim(), loginPass.value)
    if (found.role !== 'STAFF') {
      try { await admin.logout() } catch { /* 忽略 */ }
      loginError.value = '当前账号不是知识维护工作人员，请使用 staff01 / staff02 登录。'
      return
    }
    session.value = { user: found.name, role: found.role, username: found.username }
    emit('identity', found)
    page.value = '条目'
    filter.value = '全部'
    error.value = ''; notice.value = ''
    await load()
  } catch (e) {
    loginError.value = e.message || '登录失败，请稍后重试。'
  } finally {
    signing.value = false
  }
}
function fill(account) {
  loginName.value = account.username
  loginPass.value = account.password
  loginError.value = ''
}
async function signOut() {
  try { await admin.logout() } catch { /* 会话已失效也返回登录表单 */ }
  session.value = null
  loginError.value = ''
  error.value = ''; notice.value = ''
}

const page = ref('条目')
const filter = ref('全部')
const filters = ['全部', '草稿', '待审核', '已发布', '已下架']
const items = ref([])
const reviews = ref([])
const busy = ref(false)
const error = ref('')
const notice = ref('')

const showForm = ref(false)
const form = ref(blank())
const formError = ref('')
const rejectFor = ref(null)
const rejectReason = ref('')

function blank() {
  return { versionId: null, title: '', category: '校园卡', body: '', applicability: '各校区学生', sourceTitle: '校园事务服务台', validFrom: today(), validTo: '' }
}
function today() {
  const now = new Date()
  const pad = (n) => String(n).padStart(2, '0')
  return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`
}

async function run(action, success) {
  if (busy.value) return
  busy.value = true
  error.value = ''; notice.value = ''
  try {
    await action()
    if (success) notice.value = success
  } catch (e) {
    error.value = e.message || '操作失败，请稍后重试。'
  } finally {
    busy.value = false
  }
}

async function load() {
  items.value = (await admin.list(filter.value === '全部' ? null : filter.value)) || []
}
async function loadReviews() {
  reviews.value = (await admin.reviews()) || []
}
async function refresh() {
  await run(async () => { await load(); if (page.value === '审核记录') await loadReviews() })
}
function go(next) {
  page.value = next
  filter.value = '全部'
  error.value = ''; notice.value = ''
  if (next === '审核记录') run(loadReviews)
  else run(load)
}
function changeFilter(value) {
  if (filter.value === value) return
  filter.value = value
  run(load)
}
function startCreate() {
  form.value = blank()
  formError.value = ''
  showForm.value = true
}
function startEdit(item) {
  form.value = {
    versionId: item.versionId, title: item.title, category: item.category, body: item.body,
    applicability: item.applicability || '', sourceTitle: item.sourceTitle || '',
    validFrom: item.validFrom || today(), validTo: item.validTo || ''
  }
  formError.value = ''
  showForm.value = true
}
async function save() {
  formError.value = ''
  if (busy.value) return
  busy.value = true
  error.value = ''; notice.value = ''
  const payload = {
    title: form.value.title, category: form.value.category, body: form.value.body,
    applicability: form.value.applicability, sourceTitle: form.value.sourceTitle,
    validFrom: form.value.validFrom || null, validTo: form.value.validTo || null
  }
  try {
    const saved = form.value.versionId
      ? await admin.update(form.value.versionId, payload)
      : await admin.create(payload)
    showForm.value = false
    notice.value = saved ? `已保存「${saved.title}」，当前状态：${saved.status}。` : '已保存。'
    await load()
  } catch (e) {
    formError.value = e.message || '保存失败。'
  } finally {
    busy.value = false
  }
}

function act(item, name) {
  const success = {
    submit: '已提交审核，等另一位同事审核通过后生效。',
    withdraw: '已撤回，版本回到草稿。',
    approve: '已审核通过并发布，问答检索已同步。',
    offline: '已下架，检索中不再返回该条目。'
  }[name]
  run(async () => {
    const updated = await admin[name](item.versionId)
    notice.value = success + (updated ? `（${updated.status}）` : '')
    await load()
  })
}
function startReject(item) {
  rejectFor.value = item
  rejectReason.value = ''
}
async function confirmReject() {
  const item = rejectFor.value
  if (!item) return
  await run(async () => {
    await admin.reject(item.versionId, rejectReason.value.trim() || '未填写驳回原因')
    rejectFor.value = null
    notice.value = '已驳回，版本回到草稿待修改。'
    await load()
  })
}
function expireNow() {
  run(async () => {
    const result = await admin.expire()
    notice.value = `到期下架执行完成，处理 ${result.expired} 条。`
    await load()
  })
}

function isMine(item) {
  const me = identity.value.user
  return item.submitter === me || (!item.submitter && item.owner === me)
}
function canSubmit(item) { return item.status === '草稿' }
function canWithdraw(item) { return item.status === '待审核' && isMine(item) }
function canApprove(item) { return item.status === '待审核' && !isMine(item) }
function canEdit(item) { return item.status === '草稿' || item.status === '已下架' }
const canOffline = (item) => item.status === '已发布'

onMounted(async () => {
  if (session.value) { refresh(); return }
  try {
    const current = await admin.current()
    if (current.kind === 'STAFF' && current.role === 'STAFF') {
      session.value = { user: current.name, role: current.role, username: current.username }
      emit('identity', current)
      await load()
    }
  } catch { /* 未登录：显示登录表单 */ }
})
</script>

<template>
  <div v-if="!session" class="login">
    <div class="login-card">
      <div class="brand"><span class="mark" aria-hidden="true"><i></i><i></i><i></i></span>知识运营</div>
      <h1>工作人员登录</h1>
      <p class="login-hint">使用统一的工作人员账号（知识维护）；每位工作人员都能编写条目，也能审核别人的条目，自己编写或提交的条目要由另一位同事审核。</p>
      <form @submit.prevent="signIn">
        <label for="k-user">账号</label>
        <input id="k-user" v-model.trim="loginName" autocomplete="username" placeholder="例如 staff01">
        <label for="k-pass">密码</label>
        <input id="k-pass" v-model="loginPass" type="password" autocomplete="current-password" placeholder="请输入密码">
        <p v-if="loginError" class="login-error" role="alert">{{ loginError }}</p>
        <button class="primary block" :disabled="signing">{{ signing ? '登录中…' : '登录' }}</button>
      </form>
      <div class="accounts">
        <button v-for="account in ACCOUNTS" :key="account.username" type="button" :disabled="signing" @click="fill(account)">
          {{ account.name }} {{ account.username }} / {{ account.password }}
        </button>
      </div>
      <button class="link back" type="button" @click="emit('close')">返回学生端</button>
    </div>
  </div>
  <div v-else class="workspace">
    <aside class="rail">
      <div class="brand"><span class="mark" aria-hidden="true"><i></i><i></i><i></i></span>知识运营</div>
      <nav aria-label="知识运营">
        <button :aria-current="page === '条目' ? 'page' : undefined" :disabled="busy" @click="go('条目')"><span class="nav-icon" aria-hidden="true">✦</span>知识条目</button>
        <button :aria-current="page === '审核记录' ? 'page' : undefined" :disabled="busy" @click="go('审核记录')"><span class="nav-icon" aria-hidden="true">◷</span>审核记录</button>
      </nav>
      <div class="identity">
        <small>当前身份</small>
        <p class="who-line"><b>{{ identity.user }}</b> · {{ roleName[identity.role] }}</p>
        <p class="hint">自己提交的条目需由另一位同事审核通过。</p>
        <button class="switch" :disabled="busy" @click="signOut">切换账号</button>
      </div>
      <div class="account"><button :disabled="busy" @click="emit('close')">返回学生端</button></div>
    </aside>

    <main class="desk">
      <div class="breadcrumb">知识运营 <span>/</span> {{ page }}</div>
      <div class="intro">
        <h1>{{ page === '条目' ? '知识条目' : '审核记录' }}</h1>
        <p v-if="page === '条目'">草稿提交审核，另一位同事审核通过后立即生效，学生端问答马上能检索到。</p>
        <p v-else>每次新建、提交、驳回、发布和下架都在这里留痕。</p>
      </div>

      <p v-if="error" role="alert" class="alert">{{ error }} <button class="link" :disabled="busy" @click="refresh">重试</button></p>
      <p v-if="notice" role="status" class="notice">{{ notice }}</p>

      <template v-if="page === '条目'">
        <div class="toolbar">
          <div class="chips" role="group" aria-label="按状态筛选">
            <button v-for="f in filters" :key="f" :aria-pressed="filter === f" :disabled="busy" @click="changeFilter(f)">{{ f }}</button>
          </div>
          <div class="tools">
            <button class="ghost" :disabled="busy" @click="expireNow">到期下架</button>
            <button class="primary" :disabled="busy" @click="startCreate">新建条目</button>
          </div>
        </div>

        <p v-if="!items.length && !busy" class="empty">当前筛选下没有条目。</p>
        <article v-for="item in items" :key="item.versionId" class="krow">
          <header class="khead">
            <span class="code">{{ item.code }}</span>
            <h2>{{ item.title }}</h2>
            <span class="pill" :data-status="item.status">{{ item.status }}</span>
          </header>
          <p class="kbody">{{ item.body }}</p>
          <dl class="kmeta">
            <div><dt>分类</dt><dd>{{ item.category }}</dd></div>
            <div><dt>版本</dt><dd>{{ item.versionNo }}</dd></div>
            <div><dt>有效期</dt><dd>{{ item.validFrom }} → {{ item.validTo || '长期' }}</dd></div>
            <div><dt>编辑人</dt><dd>{{ item.owner || '—' }}</dd></div>
            <div v-if="item.submitter"><dt>提交人</dt><dd>{{ item.submitter }}</dd></div>
            <div><dt>更新时间</dt><dd>{{ (item.updatedAt || '').replace('T', ' ').slice(0, 16) }}</dd></div>
          </dl>
          <footer class="kacts">
            <button v-if="canEdit(item)" class="ghost" :disabled="busy" @click="startEdit(item)">编辑</button>
            <button v-if="canSubmit(item)" class="primary sm" :disabled="busy" @click="act(item, 'submit')">提交审核</button>
            <button v-if="canWithdraw(item)" class="ghost" :disabled="busy" @click="act(item, 'withdraw')">撤回</button>
            <button v-if="canApprove(item)" class="primary sm" :disabled="busy" @click="act(item, 'approve')">通过并发布</button>
            <button v-if="canApprove(item)" class="ghost danger" :disabled="busy" @click="startReject(item)">驳回</button>
            <span v-if="item.status === '待审核' && isMine(item)" class="waiting">等待其他同事审核</span>
            <button v-if="canOffline(item)" class="ghost" :disabled="busy" @click="act(item, 'offline')">下架</button>
          </footer>
        </article>
      </template>

      <template v-else>
        <p v-if="!reviews.length && !busy" class="empty">还没有审核记录。</p>
        <table v-else class="records">
          <thead><tr><th scope="col">时间</th><th scope="col">条目</th><th scope="col">动作</th><th scope="col">操作人</th><th scope="col">说明</th></tr></thead>
          <tbody>
            <tr v-for="record in reviews" :key="record.id">
              <td>{{ (record.createdAt || '').replace('T', ' ').slice(0, 16) }}</td>
              <td>{{ record.title }}</td>
              <td><span class="pill" :data-status="record.action">{{ record.action }}</span></td>
              <td>{{ record.actor }}<small v-if="record.role"> · {{ record.role }}</small></td>
              <td>{{ record.note || '—' }}</td>
            </tr>
          </tbody>
        </table>
      </template>
    </main>

    <div v-if="showForm" class="veil" @click.self="showForm = false">
      <form class="sheet" @submit.prevent="save">
        <h2>{{ form.versionId ? '编辑草稿' : '新建知识条目' }}</h2>
        <p class="sheet-hint">正文会切片进向量库；学生端问答只在规则未命中时才用它兜底。</p>
        <label for="k-title">标题</label>
        <input id="k-title" v-model="form.title" required minlength="2" maxlength="120" placeholder="例如：校园快递点取件指引">
        <label for="k-cat">分类</label>
        <select id="k-cat" v-model="form.category"><option v-for="c in categories" :key="c">{{ c }}</option></select>
        <label for="k-body">正文</label>
        <textarea id="k-body" v-model="form.body" required minlength="5" maxlength="4000" rows="5" placeholder="写清办理入口、步骤和注意事项，供检索直接引用"></textarea>
        <div class="pair">
          <div><label for="k-scope">适用范围</label><input id="k-scope" v-model="form.applicability" maxlength="120" placeholder="各校区学生"></div>
          <div><label for="k-source">来源</label><input id="k-source" v-model="form.sourceTitle" maxlength="120" placeholder="校园事务服务台"></div>
        </div>
        <div class="pair">
          <div><label for="k-from">生效日期</label><input id="k-from" v-model="form.validFrom" type="date"></div>
          <div><label for="k-to">失效日期（留空为长期）</label><input id="k-to" v-model="form.validTo" type="date"></div>
        </div>
        <p v-if="formError" class="alert" role="alert">{{ formError }}</p>
        <div class="sheet-actions">
          <button type="button" class="ghost" :disabled="busy" @click="showForm = false">取消</button>
          <button class="primary" :disabled="busy || !form.title.trim() || !form.body.trim()">{{ busy ? '保存中…' : '保存草稿' }}</button>
        </div>
      </form>
    </div>

    <div v-if="rejectFor" class="veil" @click.self="rejectFor = null">
      <form class="sheet narrow" @submit.prevent="confirmReject">
        <h2>驳回「{{ rejectFor.title }}」</h2>
        <label for="k-reason">驳回原因（会记入审核记录）</label>
        <textarea id="k-reason" v-model="rejectReason" rows="3" maxlength="500" placeholder="例如：补卡材料描述不完整，请补充照片要求"></textarea>
        <div class="sheet-actions">
          <button type="button" class="ghost" :disabled="busy" @click="rejectFor = null">取消</button>
          <button class="primary" :disabled="busy">确认驳回</button>
        </div>
      </form>
    </div>
  </div>
</template>

<style scoped>
.identity { margin-top:auto; padding-top:18px; border-top:1px solid #e3ebf7 }
.identity small { display:block; color:#7c8aa6; font-size:.72rem; letter-spacing:.08em; margin-bottom:8px }
.who-line { color:#1c2b4a; font-size:.95rem; margin:0 }
.who-line b { font-weight:650 }
.switch { margin-top:10px; width:100%; border:1px solid #d5e0f2; background:#fff; color:#3b6ef5; border-radius:8px; padding:7px 9px; font-size:.8rem; font-weight:600 }
.switch:hover:enabled { background:#f4f8ff; border-color:#9cb8f5 }
.hint { margin-top:9px; color:#7c8aa6; font-size:.72rem; line-height:1.55 }
.login { min-height:100svh; display:grid; place-items:center; background:linear-gradient(135deg,#eef4ff 0%,#f6f8fd 50%,#f1f6fb 100%); padding:24px }
.login-card { width:min(100%,420px); background:#fff; border:1px solid #e3ebf7; border-radius:16px; padding:clamp(22px,4vw,34px); box-shadow:0 28px 70px #2b4a7a24 }
.login-card .brand { color:#1c2b4a; margin-bottom:14px; border-bottom:0; padding:0 }
.login-card .mark { color:#3b6ef5 }
.login-card h1 { font:700 1.55rem/1.3 var(--serif); color:#16233f }
.login-hint { color:var(--muted); font-size:.84rem; margin:8px 0 6px; line-height:1.65 }
.login-card label { display:block; font-size:.85rem; font-weight:600; margin:14px 0 5px; color:#33446a }
.login-card input { width:100%; border:1px solid #cfdaeb; border-radius:8px; background:#fbfcff; color:var(--ink); padding:10px 12px; font-size:.95rem }
.login-card input:focus { outline:none; border-color:#6b95fb; background:#fff; box-shadow:0 0 0 3px #3b6ef524 }
.primary.block { width:100%; margin-top:18px }
.login-error { color:#b42318; background:#fdf3f2; border:1px solid #f3c2bc; border-radius:8px; padding:8px 11px; font-size:.84rem; margin:12px 0 0 }
.accounts { display:flex; flex-direction:column; gap:6px; margin-top:16px }
.accounts button { border:1px dashed #d5e0f2; background:#f8fbff; color:#4a5f86; border-radius:8px; padding:8px; font-size:.8rem }
.accounts button:hover:enabled { border-color:#9cb8f5; color:#1c2b4a; background:#f4f8ff }
.back { margin-top:14px; width:100%; background:none; border:0; color:var(--muted); font-size:.85rem; text-decoration:underline }
.toolbar { display:flex; flex-wrap:wrap; gap:14px; align-items:center; justify-content:space-between; margin:4px 0 20px }
.chips { display:flex; gap:6px; flex-wrap:wrap }
.chips button { border:1px solid #d5e0f2; background:#fff; color:#5c6a85; border-radius:999px; padding:6px 14px; font-size:.84rem }
.chips button[aria-pressed="true"] { background:linear-gradient(135deg,#3b6ef5,#5b86f7); border-color:transparent; color:#fff; font-weight:600 }
.tools { display:flex; gap:8px }
.primary.sm { padding:7px 14px; font-size:.86rem }
.ghost { border:1px solid #cfdaeb; background:#fff; color:#3c4f76; border-radius:8px; padding:8px 14px; font-size:.86rem }
.ghost:hover:enabled { border-color:#7ea6f8; background:#f4f8ff; color:#1c2b4a }
.ghost.danger { color:#b42318; border-color:#f3c2bc; background:#fdf6f5 }
.notice { margin:0 0 14px; padding:10px 14px; border-left:3px solid #2bb673; background:#eef8f2; color:#1c6b4b; border-radius:0 10px 10px 0; font-size:.9rem }
.krow { background:#fff; border:1px solid #e3ebf7; border-radius:16px; padding:clamp(16px,2vw,24px); margin-bottom:14px; box-shadow:0 8px 24px #2b4a7a0f }
.khead { display:flex; align-items:center; gap:12px; flex-wrap:wrap }
.khead h2 { font:650 1.18rem/1.4 var(--serif); letter-spacing:.01em; color:#16233f }
.code { font:600 .74rem/1 ui-monospace,Consolas,monospace; color:#3b6ef5; background:#e8efff; border-radius:5px; padding:5px 8px }
.pill { font-size:.74rem; font-weight:650; border-radius:999px; padding:3px 10px; background:#eef2f9; color:#5c6a85; white-space:nowrap }
.pill[data-status="待审核"] { background:#fff4e0; color:#9a6200 }
.pill[data-status="已发布"] { background:#e6f6ee; color:#1c7c54 }
.pill[data-status="已下架"] { background:#eef2f9; color:#5c6a85 }
.pill[data-status="驳回"] { background:#fdecea; color:#b42318 }
.pill[data-status="审核通过并发布"] { background:#e6f6ee; color:#1c7c54 }
.pill[data-status="提交审核"] { background:#fff4e0; color:#9a6200 }
.kbody { margin:10px 0 12px; color:#44557a; line-height:1.75; display:-webkit-box; -webkit-line-clamp:3; -webkit-box-orient:vertical; overflow:hidden }
.kmeta { display:flex; flex-wrap:wrap; gap:10px 26px; margin:0 0 14px; color:var(--muted); font-size:.8rem }
.kmeta dt { font-weight:600; color:#7c8aa6 }
.kmeta dd { margin:0 }
.kmeta div { display:flex; gap:6px }
.kacts { display:flex; gap:8px; flex-wrap:wrap; align-items:center; border-top:1px solid #eef2f9; padding-top:13px }
.waiting { color:var(--muted); font-size:.82rem }
.records { width:100%; border-collapse:collapse; background:#fff; border:1px solid #e3ebf7; border-radius:16px; overflow:hidden; font-size:.86rem; box-shadow:0 8px 24px #2b4a7a0f }
.records th, .records td { text-align:left; padding:11px 14px; border-bottom:1px solid #eef2f9; vertical-align:top }
.records th { background:#f4f8ff; color:#5c6a85; font-size:.78rem; letter-spacing:.04em }
.records tr:last-child td { border-bottom:0 }
.veil { position:fixed; inset:0; background:#16233f55; display:grid; place-items:center; padding:18px; z-index:20; backdrop-filter:blur(3px) }
.sheet { width:min(100%,620px); max-height:92svh; overflow:auto; background:#fff; border:1px solid #e3ebf7; border-radius:16px; padding:clamp(20px,3vw,32px); box-shadow:0 28px 70px #16233f44 }
.sheet.narrow { width:min(100%,460px) }
.sheet h2 { font:700 1.5rem/1.3 var(--serif); color:#16233f }
.sheet-hint { color:var(--muted); font-size:.84rem; margin:6px 0 4px }
.sheet label { display:block; font-size:.86rem; font-weight:600; margin:14px 0 5px; color:#33446a }
.sheet input, .sheet select, .sheet textarea { width:100%; border:1px solid #cfdaeb; border-radius:8px; background:#fbfcff; color:var(--ink); padding:9px 11px; font-size:.92rem }
.sheet input:focus, .sheet select:focus, .sheet textarea:focus { outline:none; border-color:#6b95fb; background:#fff; box-shadow:0 0 0 3px #3b6ef524 }
.sheet textarea { resize:vertical; line-height:1.7 }
.pair { display:grid; grid-template-columns:1fr 1fr; gap:14px }
.sheet-actions { display:flex; justify-content:flex-end; gap:10px; margin-top:20px }
@media(max-width:760px) { .pair { grid-template-columns:1fr } .kmeta { gap:8px 16px } }
</style>
