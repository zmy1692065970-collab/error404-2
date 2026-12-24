<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { auditApi, staffAdmin } from './module.js'

const props = defineProps({ identity: Object })
const emit = defineEmits(['logout', 'back'])

const ROLE_LABELS = { STAFF: '知识维护', AGENT: '人工客服', ADMIN: '系统管理员' }
const RESULT_LABELS = { SUCCESS: '成功', DENIED: '拒绝', FAILED: '失败' }
const FALLBACK_ROLES = ['STAFF', 'AGENT', 'ADMIN']
const FALLBACK_DEPTS = ['教务处', '学生事务中心', '后勤保障处', '校园卡服务中心']

const tab = ref('audit')
const notice = ref('')

const audit = ref([]), auditError = ref(''), auditLoading = ref(false)
const auditResult = ref(''), auditActor = ref(''), cleaning = ref(false)

const staff = ref([]), staffError = ref(''), staffLoading = ref(false)
const meta = reactive({ roles: [], departments: [] })
const editing = ref(false), saving = ref(false), formError = ref('')
const form = reactive({ id: null, username: '', name: '', role: 'STAFF', departments: [], enabled: true, password: '' })

const roles = computed(() => (meta.roles.length ? meta.roles : FALLBACK_ROLES))
const departments = computed(() => (meta.departments.length ? meta.departments : FALLBACK_DEPTS))
const isSelf = computed(() => Boolean(form.id && props.identity && props.identity.id === form.id))

function formatTime(value) {
  return value ? new Date(value).toLocaleString() : '—'
}

async function loadAudit() {
  auditLoading.value = true; auditError.value = ''
  try {
    audit.value = await auditApi.list({ result: auditResult.value, actor: auditActor.value, limit: 100 })
  } catch (e) {
    auditError.value = e.message || '读取审计事件失败。'
  } finally {
    auditLoading.value = false
  }
}

async function cleanupAudit() {
  if (cleaning.value) return
  if (!window.confirm('将清理超过保留期（默认 180 天）的审计事件，并写入一条清理记录。确定继续？')) return
  cleaning.value = true; auditError.value = ''; notice.value = ''
  try {
    const result = await auditApi.cleanup()
    notice.value = `审计清理完成：删除 ${result.removed} 条，当前保留 ${result.retentionDays} 天。`
    await loadAudit()
  } catch (e) {
    auditError.value = e.message || '清理失败，请稍后重试。'
  } finally {
    cleaning.value = false
  }
}

async function loadStaff() {
  staffLoading.value = true; staffError.value = ''
  try {
    staff.value = await staffAdmin.list()
  } catch (e) {
    staffError.value = e.message || '读取工作人员账号失败。'
  } finally {
    staffLoading.value = false
  }
}

async function loadMeta() {
  try {
    const value = await staffAdmin.meta()
    meta.roles = value.roles ?? []
    meta.departments = value.departments ?? []
  } catch {
    // 保留内置可选项，具体错误由列表请求展示
  }
}

function startCreate() {
  Object.assign(form, { id: null, username: '', name: '', role: 'STAFF', departments: [], enabled: true, password: '' })
  formError.value = ''
  editing.value = true
}

function startEdit(row) {
  Object.assign(form, {
    id: row.id, username: row.username, name: row.name, role: row.role,
    departments: [...(row.departments || [])], enabled: row.enabled, password: ''
  })
  formError.value = ''
  editing.value = true
}

function toggleDepartment(dept) {
  if (form.role !== 'AGENT') return
  const index = form.departments.indexOf(dept)
  if (index >= 0) form.departments.splice(index, 1)
  else form.departments.push(dept)
}

async function save() {
  formError.value = ''
  if (!form.name.trim()) { formError.value = '请填写姓名。'; return }
  if (form.role === 'AGENT' && !form.departments.length) { formError.value = '人工客服至少需要授权一个部门。'; return }
  const payload = {
    name: form.name.trim(),
    role: form.role,
    departments: form.role === 'AGENT' ? [...form.departments] : [],
    enabled: form.enabled
  }
  if (form.id === null) {
    if (!form.username.trim()) { formError.value = '请填写账号。'; return }
    if (form.password.length < 8) { formError.value = '初始密码至少 8 位。'; return }
    payload.username = form.username.trim()
    payload.password = form.password
  } else if (form.password) {
    if (form.password.length < 8) { formError.value = '新密码至少 8 位。'; return }
    payload.password = form.password
  }
  saving.value = true
  try {
    if (form.id === null) {
      await staffAdmin.create(payload)
      notice.value = `已创建工作人员账号 ${payload.username}。`
    } else {
      await staffAdmin.update(form.id, payload)
      notice.value = `已更新 ${form.username}；角色与部门变更在其下一次请求立即生效，停用则立即失效。`
    }
    editing.value = false
    await loadStaff()
    await loadAudit()
  } catch (e) {
    formError.value = e.message || '保存失败，请检查填写内容。'
  } finally {
    saving.value = false
  }
}

function switchTab(next) {
  if (tab.value === next) return
  tab.value = next
  notice.value = ''
  if (next === 'audit') loadAudit()
  else { loadStaff(); loadMeta() }
}

onMounted(() => { loadAudit(); loadStaff(); loadMeta() })
</script>

<template>
  <div class="workspace">
    <aside class="rail">
      <div class="brand"><span class="mark" aria-hidden="true"><i></i><i></i><i></i></span>系统管理</div>
      <nav aria-label="管理员导航">
        <button :aria-current="tab === 'audit' ? 'page' : undefined" :disabled="auditLoading || staffLoading" @click="switchTab('audit')"><span class="nav-icon" aria-hidden="true">☰</span>审计事件</button>
        <button :aria-current="tab === 'staff' ? 'page' : undefined" :disabled="auditLoading || staffLoading" @click="switchTab('staff')"><span class="nav-icon" aria-hidden="true">◉</span>账号与权限</button>
      </nav>
      <div class="admin-ident">
        <small>当前身份</small>
        <p><b>{{ identity?.name }}</b> · 系统管理员</p>
        <p class="hint">管理员只拥有技术审计与账号管理权限，不自动获得知识审核与工单处理权限。</p>
      </div>
      <div class="account">
        <span class="avatar" aria-hidden="true">{{ (identity?.name || 'A').slice(0, 1) }}</span>
        <div><small>系统管理员</small><strong>{{ identity?.username }}</strong></div>
        <button type="button" @click="emit('logout')">退出</button>
      </div>
    </aside>

    <main class="desk">
      <div class="breadcrumb">系统管理 <span>/</span> {{ tab === 'audit' ? '审计事件' : '账号与权限' }}</div>
      <p v-if="notice" role="status" class="notice">{{ notice }}</p>

      <template v-if="tab === 'audit'">
        <div class="intro"><h1>审计事件</h1><p>查看登录、权限拒绝、账号变更与知识审核发布等关键操作的留痕，不含对话正文与口令。</p></div>
        <div class="toolbar">
          <div class="filters">
            <label class="inline">结果
              <select v-model="auditResult" @change="loadAudit">
                <option value="">全部</option>
                <option v-for="(label, key) in RESULT_LABELS" :key="key" :value="key">{{ label }}</option>
              </select>
            </label>
            <form class="inline" @submit.prevent="loadAudit">
              <label class="inline">主体 <input v-model.trim="auditActor" placeholder="如 知识维护专员 / system" maxlength="40"></label>
              <button class="ghost" type="submit" :disabled="auditLoading">筛选</button>
            </form>
          </div>
          <div class="tools">
            <button class="ghost danger" type="button" :disabled="cleaning" @click="cleanupAudit">{{ cleaning ? '清理中…' : '清理过期审计' }}</button>
            <button class="ghost" type="button" :disabled="auditLoading" @click="loadAudit">{{ auditLoading ? '加载中…' : '刷新' }}</button>
          </div>
        </div>
        <p v-if="auditError" role="alert" class="alert">{{ auditError }}</p>
        <p v-if="!audit.length && !auditLoading && !auditError" class="empty">当前筛选下没有审计事件。</p>
        <div v-else class="table-wrap">
          <table class="records">
            <thead><tr><th>时间</th><th>动作</th><th>主体</th><th>结果</th><th>对象</th><th>原因 / 说明</th><th>请求标识</th></tr></thead>
            <tbody>
              <tr v-for="event in audit" :key="event.id">
                <td class="small">{{ formatTime(event.occurredAt) }}</td>
                <td><code>{{ event.action }}</code></td>
                <td>{{ event.actorName || '—' }}<small v-if="event.actorRole"> · {{ event.actorRole }}</small></td>
                <td><span class="pill" :data-result="event.result">{{ RESULT_LABELS[event.result] || event.result }}</span></td>
                <td class="small">{{ event.targetType || '—' }}<template v-if="event.targetId"><br><code>{{ event.targetId }}</code></template></td>
                <td class="small">{{ event.reason || '—' }}</td>
                <td class="small mono">{{ event.requestId || '—' }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </template>

      <template v-else>
        <div class="intro"><h1>账号与权限</h1><p>管理工作人员账号、角色与授权部门。变更在该账号下一次请求立即生效，所有变更写入审计。</p></div>
        <div class="toolbar">
          <div></div>
          <div class="tools">
            <button class="ghost" type="button" :disabled="staffLoading" @click="loadStaff">{{ staffLoading ? '加载中…' : '刷新' }}</button>
            <button class="primary" type="button" @click="startCreate">新建账号</button>
          </div>
        </div>
        <p v-if="staffError" role="alert" class="alert">{{ staffError }}</p>
        <div class="table-wrap">
          <table class="records">
            <thead><tr><th>账号</th><th>姓名</th><th>角色</th><th>授权部门</th><th>状态</th><th>创建时间</th><th></th></tr></thead>
            <tbody>
              <tr v-for="row in staff" :key="row.id">
                <td><code>{{ row.username }}</code></td>
                <td>{{ row.name }}</td>
                <td>{{ ROLE_LABELS[row.role] || row.role }}</td>
                <td class="small">{{ row.departments?.length ? row.departments.join('、') : '—' }}</td>
                <td><span class="pill" :data-status="row.enabled ? '启用' : '停用'">{{ row.enabled ? '启用' : '停用' }}</span></td>
                <td class="small">{{ formatTime(row.createdAt) }}</td>
                <td><button class="ghost sm" type="button" @click="startEdit(row)">编辑</button></td>
              </tr>
              <tr v-if="!staff.length && !staffLoading && !staffError"><td colspan="7" class="empty">暂无工作人员账号。</td></tr>
            </tbody>
          </table>
        </div>

        <div v-if="editing" class="veil" @click.self="editing = false">
          <form class="sheet" @submit.prevent="save">
            <h2>{{ form.id ? '编辑账号' : '新建工作人员账号' }}</h2>
            <p class="sheet-hint">角色与部门变更后，该账号现有会话的下一次请求立即生效；停用后现有会话立即失效。</p>
            <div class="pair">
              <div>
                <label for="s-username">账号</label>
                <input id="s-username" v-model="form.username" :disabled="!!form.id" required maxlength="24" pattern="[a-z0-9_]{4,24}" placeholder="4~24 位小写字母/数字/下划线">
              </div>
              <div>
                <label for="s-name">姓名</label>
                <input id="s-name" v-model="form.name" required maxlength="64" placeholder="如 张三">
              </div>
            </div>
            <div class="pair">
              <div>
                <label for="s-role">角色</label>
                <select id="s-role" v-model="form.role" :disabled="isSelf">
                  <option v-for="role in roles" :key="role" :value="role">{{ ROLE_LABELS[role] || role }}</option>
                </select>
              </div>
              <div>
                <label for="s-pass">{{ form.id ? '重置密码（留空不修改）' : '初始密码' }}</label>
                <input id="s-pass" v-model="form.password" type="password" :required="!form.id" minlength="8" maxlength="128" autocomplete="new-password" placeholder="至少 8 位">
              </div>
            </div>
            <template v-if="form.role === 'AGENT'">
              <label>授权部门（人工客服至少选一个）</label>
              <div class="dept-options">
                <label v-for="dept in departments" :key="dept" class="check">
                  <input type="checkbox" :checked="form.departments.includes(dept)" @change="toggleDepartment(dept)">{{ dept }}
                </label>
              </div>
            </template>
            <label v-if="form.id" class="check status-check"><input v-model="form.enabled" type="checkbox" :disabled="isSelf"> 启用账号</label>
            <p v-if="isSelf" class="sheet-hint">当前登录的管理员不能停用或降级自己，系统至少保留一个启用的管理员。</p>
            <p v-if="formError" class="alert" role="alert">{{ formError }}</p>
            <div class="sheet-actions">
              <button type="button" class="ghost" :disabled="saving" @click="editing = false">取消</button>
              <button class="primary" :disabled="saving">{{ saving ? '保存中…' : '保存' }}</button>
            </div>
          </form>
        </div>
      </template>
    </main>
  </div>
</template>

<style scoped>
.admin-ident { margin-top: auto; padding-top: 18px; border-top: 1px solid #e3ebf7 }
.admin-ident small { display: block; color: #7c8aa6; font-size: .72rem; letter-spacing: .08em; margin-bottom: 8px }
.admin-ident p { margin: 0; color: #1c2b4a; font-size: .92rem }
.admin-ident .hint { margin-top: 8px; color: #7c8aa6; font-size: .72rem; line-height: 1.55 }
.toolbar { display: flex; flex-wrap: wrap; gap: 12px; align-items: center; justify-content: space-between; margin: 4px 0 18px }
.filters { display: flex; gap: 12px; flex-wrap: wrap; align-items: center }
.inline { display: inline-flex; align-items: center; gap: 6px; font-size: .84rem; color: #5c6a85 }
.inline input, .inline select { border: 1px solid #cfdaeb; border-radius: 8px; background: #fbfcff; color: #1c2b4a; padding: 6px 10px; font-size: .85rem }
.tools { display: flex; gap: 8px }
.ghost { border: 1px solid #cfdaeb; background: #fff; color: #3c4f76; border-radius: 8px; padding: 8px 14px; font-size: .86rem }
.ghost:hover:enabled { border-color: #7ea6f8; background: #f4f8ff; color: #1c2b4a }
.ghost.danger { color: #b42318; border-color: #f3c2bc; background: #fdf6f5 }
.ghost.sm { padding: 5px 11px; font-size: .8rem }
.primary { padding: 8px 16px; font-size: .86rem }
.notice { margin: 0 0 14px; padding: 10px 14px; border-left: 3px solid #2bb673; background: #eef8f2; color: #1c6b4b; border-radius: 0 10px 10px 0; font-size: .9rem }
.alert { color: #b42318; background: #fdf3f2; border: 1px solid #f3c2bc; border-radius: 8px; padding: 8px 11px; font-size: .86rem; margin: 10px 0 }
.empty { color: #6b7c99; margin: 14px 0 }
.table-wrap { overflow-x: auto; border-radius: 16px; border: 1px solid #e3ebf7; background: #fff; box-shadow: 0 8px 24px #2b4a7a0f }
.records { width: 100%; border-collapse: collapse; font-size: .84rem; min-width: 760px }
.records th, .records td { text-align: left; padding: 10px 12px; border-bottom: 1px solid #eef2f9; vertical-align: top }
.records th { background: #f4f8ff; color: #5c6a85; font-size: .76rem; letter-spacing: .04em; font-weight: 600; white-space: nowrap }
.records tr:last-child td { border-bottom: 0 }
.records code { background: #eef3fc; color: #3b6ef5; border-radius: 4px; padding: 1px 5px; font-size: .78rem }
.small { font-size: .8rem; color: #5c6a85 }
.mono { font-family: ui-monospace, Consolas, monospace; font-size: .76rem; color: #7c8aa6 }
.pill { font-size: .74rem; font-weight: 650; border-radius: 999px; padding: 2px 9px; background: #eef2f9; color: #5c6a85; white-space: nowrap }
.pill[data-result="SUCCESS"] { background: #e6f6ee; color: #1c7c54 }
.pill[data-result="DENIED"] { background: #fdecea; color: #b42318 }
.pill[data-result="FAILED"] { background: #fff4e0; color: #9a6200 }
.pill[data-status="启用"] { background: #e6f6ee; color: #1c7c54 }
.veil { position: fixed; inset: 0; background: #16233f55; display: grid; place-items: center; padding: 18px; z-index: 20; backdrop-filter: blur(3px) }
.sheet { width: min(100%, 620px); max-height: 92svh; overflow: auto; background: #fff; border: 1px solid #e3ebf7; border-radius: 16px; padding: clamp(20px, 3vw, 32px); box-shadow: 0 28px 70px #16233f44 }
.sheet h2 { font: 700 1.5rem/1.3 var(--serif); color: #16233f }
.sheet-hint { color: #6b7c99; font-size: .82rem; margin: 6px 0 4px; line-height: 1.65 }
.sheet label { display: block; font-size: .85rem; font-weight: 600; margin: 14px 0 5px; color: #33446a }
.sheet input, .sheet select { width: 100%; border: 1px solid #cfdaeb; border-radius: 8px; background: #fbfcff; color: var(--ink); padding: 9px 11px; font-size: .92rem }
.sheet input:disabled, .sheet select:disabled { background: #eef2f9; color: #7c8aa6 }
.sheet input:focus, .sheet select:focus { outline: none; border-color: #6b95fb; background: #fff; box-shadow: 0 0 0 3px #3b6ef524 }
.pair { display: grid; grid-template-columns: 1fr 1fr; gap: 14px }
.dept-options { display: flex; flex-wrap: wrap; gap: 8px 18px; margin: 4px 0 }
.sheet .check { display: inline-flex; align-items: center; gap: 7px; margin: 8px 0 0; font-weight: 500; color: #3c4f76; font-size: .86rem }
.sheet .check input { width: auto }
.status-check { margin-top: 14px !important }
.sheet-actions { display: flex; justify-content: flex-end; gap: 10px; margin-top: 20px }
@media (max-width: 760px) { .pair { grid-template-columns: 1fr } .admin-ident { display: none } }
</style>
