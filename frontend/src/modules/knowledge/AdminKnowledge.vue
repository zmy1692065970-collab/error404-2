<script setup>
import { ref, computed, onMounted, watch } from 'vue'
import { admin, categories } from './module.js'

const emit = defineEmits(['close'])
const savedUser = localStorage.getItem('k-admin-user') || '林编辑'
const savedRole = localStorage.getItem('k-admin-role') || 'EDITOR'
const identity = ref({ user: savedUser, role: savedRole })
const roleName = { EDITOR: '编辑员', REVIEWER: '审核员' }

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
function persist() {
  localStorage.setItem('k-admin-user', identity.value.user)
  localStorage.setItem('k-admin-role', identity.value.role)
}
watch(identity, persist, { deep: true })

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
  items.value = (await admin.list(identity.value, filter.value === '全部' ? null : filter.value)) || []
}
async function loadReviews() {
  reviews.value = (await admin.reviews(identity.value)) || []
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
function switchRole(role) {
  identity.value = { ...identity.value, role }
  notice.value = role === 'REVIEWER' ? '已切换为审核员：可以审批别人提交的条目。' : '已切换为编辑员：可以新建和提交条目。'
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
      ? await admin.update(identity.value, form.value.versionId, payload)
      : await admin.create(identity.value, payload)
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
    submit: '已提交审核，切换为审核员即可审批。',
    withdraw: '已撤回，版本回到草稿。',
    approve: '已审核通过并发布，问答检索已同步。',
    offline: '已下架，检索中不再返回该条目。'
  }[name]
  run(async () => {
    const updated = await admin[name === 'approve' ? 'approve' : name](identity.value, item.versionId)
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
    await admin.reject(identity.value, item.versionId, rejectReason.value.trim() || '未填写驳回原因')
    rejectFor.value = null
    notice.value = '已驳回，版本回到草稿待修改。'
    await load()
  })
}
function expireNow() {
  run(async () => {
    const result = await admin.expire(identity.value)
    notice.value = `到期下架执行完成，处理 ${result.expired} 条。`
    await load()
  })
}

function canSubmit(item) { return item.status === '草稿' && identity.value.role !== 'REVIEWER' || item.status === '草稿' }
function canApprove(item) { return item.status === '待审核' && identity.value.role === 'REVIEWER' }
function canEdit(item) { return item.status === '草稿' || item.status === '已下架' }
const isReviewer = computed(() => identity.value.role === 'REVIEWER')

onMounted(refresh)
</script>

<template>
  <div class="workspace">
    <aside class="rail">
      <div class="brand"><span class="mark" aria-hidden="true"><i></i><i></i><i></i></span>知识运营</div>
      <nav aria-label="知识运营">
        <button :aria-current="page === '条目' ? 'page' : undefined" :disabled="busy" @click="go('条目')"><span class="nav-icon" aria-hidden="true">✦</span>知识条目</button>
        <button :aria-current="page === '审核记录' ? 'page' : undefined" :disabled="busy" @click="go('审核记录')"><span class="nav-icon" aria-hidden="true">◷</span>审核记录</button>
      </nav>
      <div class="identity">
        <small>演示身份</small>
        <div class="seg" role="group" aria-label="切换演示身份">
          <button :aria-pressed="identity.role === 'EDITOR'" :disabled="busy" @click="switchRole('EDITOR')">编辑员</button>
          <button :aria-pressed="identity.role === 'REVIEWER'" :disabled="busy" @click="switchRole('REVIEWER')">审核员</button>
        </div>
        <label class="who"><span class="sr">操作人</span><input v-model.trim="identity.user" maxlength="24" placeholder="操作人" aria-label="操作人"></label>
        <p class="hint">编辑与审批分离：审核自己提交的条目会被拒绝。</p>
      </div>
      <div class="account"><button :disabled="busy" @click="emit('close')">返回学生端</button></div>
    </aside>

    <main class="desk">
      <div class="breadcrumb">知识运营 <span>/</span> {{ page }}</div>
      <div class="intro">
        <h1>{{ page === '条目' ? '知识条目' : '审核记录' }}</h1>
        <p v-if="page === '条目'">草稿提交审核，审核员通过后立即生效，学生端问答马上能检索到。</p>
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
            <div><dt>更新时间</dt><dd>{{ (item.updatedAt || '').replace('T', ' ').slice(0, 16) }}</dd></div>
          </dl>
          <footer class="kacts">
            <button v-if="canEdit(item)" class="ghost" :disabled="busy" @click="startEdit(item)">编辑</button>
            <button v-if="item.status === '草稿'" class="primary sm" :disabled="busy" @click="act(item, 'submit')">提交审核</button>
            <button v-if="item.status === '待审核'" class="ghost" :disabled="busy" @click="act(item, 'withdraw')">撤回</button>
            <button v-if="canApprove(item)" class="primary sm" :disabled="busy" @click="act(item, 'approve')">通过并发布</button>
            <button v-if="canApprove(item)" class="ghost danger" :disabled="busy" @click="startReject(item)">驳回</button>
            <button v-if="item.status === '已发布' && isReviewer" class="ghost" :disabled="busy" @click="act(item, 'offline')">下架</button>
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
.identity { margin-top:auto; padding-top:18px; border-top:1px solid #ffffff29 }
.identity small { display:block; color:#bbc8d1; font-size:.72rem; letter-spacing:.08em; margin-bottom:8px }
.seg { display:flex; gap:4px; background:#ffffff14; padding:3px; border-radius:6px }
.seg button { flex:1; border:0; background:transparent; color:#dce5e8; border-radius:4px; padding:7px 4px; font-size:.82rem }
.seg button[aria-pressed="true"] { background:#f2f0e7; color:var(--ink); font-weight:650 }
.who input { width:100%; margin-top:8px; border:1px solid #ffffff33; background:#ffffff10; color:#f2f1e9; border-radius:5px; padding:7px 9px; font-size:.82rem }
.hint { margin-top:9px; color:#aebdc7; font-size:.72rem; line-height:1.5 }
.toolbar { display:flex; flex-wrap:wrap; gap:14px; align-items:center; justify-content:space-between; margin:4px 0 20px }
.chips { display:flex; gap:6px; flex-wrap:wrap }
.chips button { border:1px solid var(--line); background:#fff; color:var(--muted); border-radius:999px; padding:6px 14px; font-size:.84rem }
.chips button[aria-pressed="true"] { background:var(--navy); border-color:var(--navy); color:#fff }
.tools { display:flex; gap:8px }
.primary.sm { padding:7px 14px; font-size:.86rem }
.ghost { border:1px solid #c3cbcd; background:#fff; color:var(--ink); border-radius:6px; padding:8px 14px; font-size:.86rem }
.ghost:hover:enabled { border-color:var(--navy) }
.ghost.danger { color:#983b28; border-color:#e0c3b8 }
.notice { margin:0 0 14px; padding:10px 14px; border-left:3px solid #6b8f71; background:#eef3ec; color:#2f4a35; border-radius:0 6px 6px 0; font-size:.9rem }
.krow { background:#fff; border:1px solid var(--line); border-radius:10px; padding:clamp(16px,2vw,24px); margin-bottom:14px }
.khead { display:flex; align-items:center; gap:12px; flex-wrap:wrap }
.khead h2 { font:650 1.18rem/1.4 var(--serif); letter-spacing:.01em }
.code { font:600 .74rem/1 ui-monospace,Consolas,monospace; color:#795d42; background:#efe9dd; border-radius:4px; padding:5px 7px }
.pill { font-size:.74rem; font-weight:650; border-radius:999px; padding:3px 10px; background:#ececea; color:#54606a; white-space:nowrap }
.pill[data-status="待审核"] { background:#f6e8cd; color:#7a5517 }
.pill[data-status="已发布"] { background:#dfeadd; color:#2f5a37 }
.pill[data-status="已下架"] { background:#efe3df; color:#8a4a37 }
.pill[data-status="驳回"] { background:#f3e0da; color:#8a3f2b }
.pill[data-status="审核通过并发布"] { background:#dfeadd; color:#2f5a37 }
.pill[data-status="提交审核"] { background:#f6e8cd; color:#7a5517 }
.kbody { margin:10px 0 12px; color:#3d4a55; line-height:1.75; display:-webkit-box; -webkit-line-clamp:3; -webkit-box-orient:vertical; overflow:hidden }
.kmeta { display:flex; flex-wrap:wrap; gap:10px 26px; margin:0 0 14px; color:var(--muted); font-size:.8rem }
.kmeta dt { font-weight:600; color:#7b858c }
.kmeta dd { margin:0 }
.kmeta div { display:flex; gap:6px }
.kacts { display:flex; gap:8px; flex-wrap:wrap; border-top:1px solid #ececea; padding-top:13px }
.records { width:100%; border-collapse:collapse; background:#fff; border:1px solid var(--line); border-radius:10px; overflow:hidden; font-size:.86rem }
.records th, .records td { text-align:left; padding:11px 14px; border-bottom:1px solid #ececea; vertical-align:top }
.records th { background:#f4f2ec; color:#54606a; font-size:.78rem; letter-spacing:.04em }
.records tr:last-child td { border-bottom:0 }
.veil { position:fixed; inset:0; background:#1d344766; display:grid; place-items:center; padding:18px; z-index:20 }
.sheet { width:min(100%,620px); max-height:92svh; overflow:auto; background:#fdfcf9; border-radius:12px; padding:clamp(20px,3vw,32px); box-shadow:0 30px 60px #10202c44 }
.sheet.narrow { width:min(100%,460px) }
.sheet h2 { font:700 1.5rem/1.3 var(--serif) }
.sheet-hint { color:var(--muted); font-size:.84rem; margin:6px 0 4px }
.sheet label { display:block; font-size:.86rem; font-weight:600; margin:14px 0 5px }
.sheet input, .sheet select, .sheet textarea { width:100%; border:1px solid #bac3c6; border-radius:5px; background:#fff; color:var(--ink); padding:9px 11px; font-size:.92rem }
.sheet textarea { resize:vertical; line-height:1.7 }
.pair { display:grid; grid-template-columns:1fr 1fr; gap:14px }
.sheet-actions { display:flex; justify-content:flex-end; gap:10px; margin-top:20px }
@media(max-width:760px) { .pair { grid-template-columns:1fr } .kmeta { gap:8px 16px } }
</style>
