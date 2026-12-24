<script setup>
import { computed, onMounted, ref } from 'vue'
import { admin, categories } from './module.js'

const props = defineProps({ identity: Object })
const emit = defineEmits(['logout'])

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
const MAX_BODY = 20000
const importing = ref(false)
const importError = ref('')
const importNotice = ref('')
const rejectFor = ref(null)
const rejectReason = ref('')
const pageIndex = ref(0)
const pageSize = 20
const total = ref(0)
const query = ref('')
const appliedQuery = ref('')
const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize)))
const showValidity = ref(false)
const validityForm = ref({ versionId: '', title: '', validFrom: '', validTo: '' })
const validityError = ref('')
const detailItem = ref(null)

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
  const result = await admin.listPage(filter.value === '全部' ? null : filter.value, appliedQuery.value, pageIndex.value, pageSize)
  items.value = (result && result.items) || []
  total.value = (result && result.total) || 0
  if (!items.value.length && pageIndex.value > 0 && total.value > 0) {
    pageIndex.value = Math.max(0, totalPages.value - 1)
    const retry = await admin.listPage(filter.value === '全部' ? null : filter.value, appliedQuery.value, pageIndex.value, pageSize)
    items.value = (retry && retry.items) || []
    total.value = (retry && retry.total) || 0
  }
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
  pageIndex.value = 0
  query.value = ''
  appliedQuery.value = ''
  error.value = ''; notice.value = ''
  if (next === '审核记录') run(loadReviews)
  else run(load)
}
function changeFilter(value) {
  if (filter.value === value) return
  filter.value = value
  pageIndex.value = 0
  run(load)
}
function search() {
  appliedQuery.value = query.value.trim()
  pageIndex.value = 0
  run(load)
}
function goPage(delta) {
  const next = pageIndex.value + delta
  if (next < 0 || next >= totalPages.value) return
  pageIndex.value = next
  run(load)
}
function startValidity(item) {
  validityForm.value = { versionId: item.versionId, title: item.title, validFrom: item.validFrom || '', validTo: item.validTo || '' }
  validityError.value = ''
  showValidity.value = true
}
async function saveValidity() {
  validityError.value = ''
  if (busy.value) return
  if (!validityForm.value.validFrom) { validityError.value = '请填写生效日期。'; return }
  busy.value = true
  error.value = ''; notice.value = ''
  try {
    const updated = await admin.validity(validityForm.value.versionId, {
      validFrom: validityForm.value.validFrom,
      validTo: validityForm.value.validTo || null
    })
    showValidity.value = false
    notice.value = updated && updated.status === '已下架'
      ? `有效期已调整，失效日期早于今天，条目已自动下架。`
      : '有效期已调整并立即生效。'
    await load()
  } catch (e) {
    validityError.value = e.message || '调整有效期失败。'
  } finally {
    busy.value = false
  }
}
function startCreate() {
  form.value = blank()
  formError.value = ''
  importError.value = ''
  importNotice.value = ''
  showForm.value = true
}
function startEdit(item) {
  form.value = {
    versionId: item.versionId, title: item.title, category: item.category, body: item.body,
    applicability: item.applicability || '', sourceTitle: item.sourceTitle || '',
    validFrom: item.validFrom || today(), validTo: item.validTo || ''
  }
  formError.value = ''
  importError.value = ''
  importNotice.value = ''
  showForm.value = true
}
function openDetail(item) {
  detailItem.value = item
}
async function importFile(event) {
  const file = event.target.files && event.target.files[0]
  event.target.value = ''
  if (!file) return
  importError.value = ''
  importNotice.value = ''
  if (file.size > 2 * 1024 * 1024) {
    importError.value = '文件不能超过 2MB。'
    return
  }
  importing.value = true
  try {
    const result = await admin.importFile(file)
    if (result.title) form.value.title = result.title
    form.value.body = result.body || ''
    importNotice.value = `已从「${result.filename}」导入约 ${result.charCount} 字，可继续修改后保存。`
  } catch (e) {
    importError.value = e.message || '文件导入失败，请稍后重试。'
  } finally {
    importing.value = false
  }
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
  const me = props.identity?.name || ''
  return item.submitter === me || (!item.submitter && item.owner === me)
}
function canSubmit(item) { return item.status === '草稿' }
function canWithdraw(item) { return item.status === '待审核' && isMine(item) }
function canApprove(item) { return item.status === '待审核' && !isMine(item) }
function canEdit(item) { return item.status === '草稿' || item.status === '已下架' }
const canOffline = (item) => item.status === '已发布'
const canValidity = (item) => item.status !== '待审核'
onMounted(() => run(load))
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
        <small>当前身份</small>
        <p class="who-line"><b>{{ identity?.name }}</b> · 知识维护</p>
        <p class="hint">自己提交的条目需由另一位同事审核通过。</p>
      </div>
      <div class="account">
        <span class="avatar" aria-hidden="true">{{ (identity?.name || '知').slice(0, 1) }}</span>
        <div><small>知识维护</small><strong>{{ identity?.username }}</strong></div>
        <button type="button" :disabled="busy" @click="emit('logout')">退出</button>
      </div>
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
            <form class="search" role="search" @submit.prevent="search">
              <input v-model="query" type="search" maxlength="60" placeholder="搜索标题、编号或来源" aria-label="搜索知识条目">
              <button type="submit" class="ghost" :disabled="busy">搜索</button>
            </form>
            <button class="ghost" :disabled="busy" @click="expireNow">到期下架</button>
            <button class="primary" :disabled="busy" @click="startCreate">新建条目</button>
          </div>
        </div>
        <p class="result-count">共 {{ total }} 条{{ appliedQuery ? `，关键词「${appliedQuery}」` : '' }}，第 {{ pageIndex + 1 }} / {{ totalPages }} 页</p>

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
            <button class="ghost" :disabled="busy" @click="openDetail(item)">查看详情</button>
            <button v-if="canEdit(item)" class="ghost" :disabled="busy" @click="startEdit(item)">编辑</button>
            <button v-if="canSubmit(item)" class="primary sm" :disabled="busy" @click="act(item, 'submit')">提交审核</button>
            <button v-if="canWithdraw(item)" class="ghost" :disabled="busy" @click="act(item, 'withdraw')">撤回</button>
            <button v-if="canApprove(item)" class="primary sm" :disabled="busy" @click="act(item, 'approve')">通过并发布</button>
            <button v-if="canApprove(item)" class="ghost danger" :disabled="busy" @click="startReject(item)">驳回</button>
            <span v-if="item.status === '待审核' && isMine(item)" class="waiting">等待其他同事审核</span>
            <button v-if="canValidity(item)" class="ghost" :disabled="busy" @click="startValidity(item)">调整有效期</button>
            <button v-if="canOffline(item)" class="ghost" :disabled="busy" @click="act(item, 'offline')">下架</button>
          </footer>
        </article>
        <div v-if="total > pageSize" class="pager">
          <button class="ghost" :disabled="busy || pageIndex === 0" @click="goPage(-1)">上一页</button>
          <span>第 {{ pageIndex + 1 }} / {{ totalPages }} 页</span>
          <button class="ghost" :disabled="busy || pageIndex >= totalPages - 1" @click="goPage(1)">下一页</button>
        </div>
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
        <div class="import-box">
          <label for="k-file">从 Word / Markdown 导入</label>
          <input id="k-file" type="file" accept=".doc,.docx,.md,.markdown" :disabled="busy || importing" @change="importFile">
          <p class="import-hint">支持 .docx、.doc 与 .md；导入后自动填入标题和正文，可继续修改。文件不超过 2MB。</p>
          <p v-if="importing" class="okmsg">正在解析文档…</p>
          <p v-if="importNotice" class="okmsg" role="status">{{ importNotice }}</p>
          <p v-if="importError" class="alert" role="alert">{{ importError }}</p>
        </div>
        <label for="k-title">标题</label>
        <input id="k-title" v-model="form.title" required minlength="2" maxlength="120" placeholder="例如：校园快递点取件指引">
        <label for="k-cat">分类</label>
        <select id="k-cat" v-model="form.category"><option v-for="c in categories" :key="c">{{ c }}</option></select>
        <label for="k-body">正文<span class="count" :class="{ over: form.body.length > MAX_BODY }">{{ form.body.length }} / {{ MAX_BODY }}</span></label>
        <textarea id="k-body" v-model="form.body" required minlength="5" maxlength="20000" rows="5" placeholder="写清办理入口、步骤和注意事项，供检索直接引用"></textarea>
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
          <button class="primary" :disabled="busy || importing || !form.title.trim() || !form.body.trim()">{{ busy ? '保存中…' : '保存草稿' }}</button>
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

    <div v-if="showValidity" class="veil" @click.self="showValidity = false">
      <form class="sheet narrow" @submit.prevent="saveValidity">
        <h2>调整有效期</h2>
        <p class="sheet-hint">「{{ validityForm.title }}」：已发布条目修改后立即生效并同步检索；失效日期填今天之前会立即下架。</p>
        <div class="pair">
          <div><label for="k-vfrom">生效日期</label><input id="k-vfrom" v-model="validityForm.validFrom" type="date" required></div>
          <div><label for="k-vto">失效日期（留空为长期）</label><input id="k-vto" v-model="validityForm.validTo" type="date"></div>
        </div>
        <p v-if="validityError" class="alert" role="alert">{{ validityError }}</p>
        <div class="sheet-actions">
          <button type="button" class="ghost" :disabled="busy" @click="showValidity = false">取消</button>
          <button class="primary" :disabled="busy">{{ busy ? '保存中…' : '保存有效期' }}</button>
        </div>
      </form>
    </div>

    <div v-if="detailItem" class="veil" @click.self="detailItem = null">
      <section class="sheet detail-sheet" role="dialog" aria-modal="true" aria-labelledby="k-detail-title">
        <header class="detail-head">
          <div class="khead">
            <span class="code">{{ detailItem.code }}</span>
            <h2 id="k-detail-title">{{ detailItem.title }}</h2>
            <span class="pill" :data-status="detailItem.status">{{ detailItem.status }}</span>
          </div>
          <button type="button" class="ghost" @click="detailItem = null">关闭</button>
        </header>
        <dl class="detail-meta">
          <div><dt>分类</dt><dd>{{ detailItem.category }}</dd></div>
          <div><dt>版本</dt><dd>{{ detailItem.versionNo }}</dd></div>
          <div><dt>适用范围</dt><dd>{{ detailItem.applicability || '—' }}</dd></div>
          <div><dt>来源</dt><dd>{{ detailItem.sourceTitle || '—' }}</dd></div>
          <div><dt>有效期</dt><dd>{{ detailItem.validFrom }} → {{ detailItem.validTo || '长期' }}</dd></div>
          <div><dt>编辑人</dt><dd>{{ detailItem.owner || '—' }}</dd></div>
          <div v-if="detailItem.submitter"><dt>提交人</dt><dd>{{ detailItem.submitter }}</dd></div>
          <div><dt>更新时间</dt><dd>{{ (detailItem.updatedAt || '').replace('T', ' ').slice(0, 16) }}</dd></div>
        </dl>
        <h3 class="detail-label">正文</h3>
        <div class="detail-body">{{ detailItem.body || '（暂无正文）' }}</div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.identity { margin-top:auto; padding-top:18px; border-top:1px solid #e3ebf7 }
.identity small { display:block; color:#7c8aa6; font-size:.72rem; letter-spacing:.08em; margin-bottom:8px }
.who-line { color:#1c2b4a; font-size:.92rem; margin:0 }
.who-line b { font-weight:650 }
.hint { margin-top:8px; color:#7c8aa6; font-size:.72rem; line-height:1.55 }
.toolbar { display:flex; flex-wrap:wrap; gap:14px; align-items:center; justify-content:space-between; margin:4px 0 20px }
.chips { display:flex; gap:6px; flex-wrap:wrap }
.chips button { border:1px solid #d5e0f2; background:#fff; color:#5c6a85; border-radius:999px; padding:6px 14px; font-size:.84rem }
.chips button[aria-pressed="true"] { background:linear-gradient(135deg,#3b6ef5,#5b86f7); border-color:transparent; color:#fff; font-weight:600 }
.tools { display:flex; gap:8px }
.search { display:flex; gap:6px }
.search input { width:190px; border:1px solid #cfdaeb; border-radius:8px; background:#fff; padding:7px 10px; font-size:.86rem; color:var(--ink) }
.search input:focus { outline:none; border-color:#6b95fb; box-shadow:0 0 0 3px #3b6ef524 }
.result-count { margin:-8px 0 14px; color:var(--muted); font-size:.82rem }
.pager { display:flex; align-items:center; justify-content:center; gap:14px; margin:6px 0 22px; color:var(--muted); font-size:.84rem }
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
.import-box { margin-top:14px; padding:12px 14px; border:1px dashed #cfdaeb; border-radius:10px; background:#f7faff }
.import-box label { margin-top:0 }
.import-box input[type=file] { padding:6px 8px; font-size:.84rem; background:#fff }
.import-hint { margin:8px 0 0; color:var(--muted); font-size:.78rem; line-height:1.5 }
.okmsg { margin:8px 0 0; color:#1c6b4b; font-size:.84rem }
.import-box .alert { margin:8px 0 0 }
.count { float:right; font-weight:500; color:#7c8aa6; font-size:.78rem }
.count.over { color:#b42318 }
.sheet label { display:block; font-size:.86rem; font-weight:600; margin:14px 0 5px; color:#33446a }
.sheet input, .sheet select, .sheet textarea { width:100%; border:1px solid #cfdaeb; border-radius:8px; background:#fbfcff; color:var(--ink); padding:9px 11px; font-size:.92rem }
.sheet input:focus, .sheet select:focus, .sheet textarea:focus { outline:none; border-color:#6b95fb; background:#fff; box-shadow:0 0 0 3px #3b6ef524 }
.sheet textarea { resize:vertical; line-height:1.7 }
.pair { display:grid; grid-template-columns:1fr 1fr; gap:14px }
.sheet-actions { display:flex; justify-content:flex-end; gap:10px; margin-top:20px }
.detail-sheet { width:min(100%,760px) }
.detail-head { display:flex; align-items:flex-start; justify-content:space-between; gap:14px }
.detail-head .khead { flex:1; min-width:0 }
.detail-head .khead h2 { font-size:1.35rem }
.detail-meta { display:grid; grid-template-columns:1fr 1fr; gap:10px 24px; margin:16px 0 0; padding:14px 16px; background:#f7faff; border:1px solid #e3ebf7; border-radius:12px; color:var(--muted); font-size:.82rem }
.detail-meta div { display:flex; gap:8px; min-width:0 }
.detail-meta dt { flex:none; font-weight:600; color:#7c8aa6 }
.detail-meta dd { margin:0; min-width:0; word-break:break-word }
.detail-label { margin:18px 0 8px; font-size:.86rem; font-weight:600; color:#33446a }
.detail-body { max-height:50svh; overflow:auto; white-space:pre-wrap; word-break:break-word; line-height:1.85; background:#fbfcff; border:1px solid #e3ebf7; border-radius:12px; padding:14px 16px; color:#33446a; font-size:.92rem }
@media(max-width:760px) { .identity { display:none } .pair { grid-template-columns:1fr } .kmeta { gap:8px 16px } }
</style>
