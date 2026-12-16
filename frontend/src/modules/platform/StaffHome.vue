<script setup>
import { computed } from 'vue'

const props = defineProps({ identity: Object })
const emit = defineEmits(['logout', 'back'])

const ROLE_LABELS = { AGENT: '人工客服', ADMIN: '系统管理员', STAFF: '知识维护工作人员' }
const roleLabel = computed(() => ROLE_LABELS[props.identity?.role] || props.identity?.role || '')
const initial = computed(() => (props.identity?.name || props.identity?.username || '?').slice(0, 1))
const isAgent = computed(() => props.identity?.role === 'AGENT')
const isAdmin = computed(() => props.identity?.role === 'ADMIN')
</script>

<template>
  <main class="staff-shell">
    <section class="staff-card">
      <header class="staff-head">
        <span class="staff-avatar" aria-hidden="true">{{ initial }}</span>
        <div>
          <h1>{{ roleLabel }}工作台</h1>
          <p class="staff-who">{{ identity.name }} <span>{{ identity.username }}</span></p>
        </div>
      </header>

      <div v-if="isAgent" class="staff-block">
        <h2>授权部门</h2>
        <ul class="dept-list">
          <li v-for="dept in identity.departments" :key="dept">{{ dept }}</li>
          <li v-if="!identity.departments?.length" class="muted">尚未授权任何部门</li>
        </ul>
        <p class="staff-note">
          仅能受理并答复授权部门的咨询单（跨部门请求会被服务端拒绝）。
          咨询单受理、答复与确认关闭的页面由成员 D 在 tickets 模块接入，届时直接复用当前会话身份。
        </p>
      </div>

      <div v-else-if="isAdmin" class="staff-block">
        <h2>技术审计</h2>
        <p class="staff-note">
          管理员可查询全局审计事件（<code>GET /api/v1/platform/audit-events</code>），
          默认只含主体、动作、对象、结果、时间与请求标识，不含对话正文。
          管理员的技术权限不自动等于业务数据权限：知识运营台与咨询单需要对应的知识维护 / 客服角色。
        </p>
      </div>

      <div v-else class="staff-block">
        <p class="staff-note">
          当前身份（{{ identity.username }}）没有可进入的工作台，请使用知识维护工作人员账号进入知识运营台。
        </p>
      </div>

      <footer class="staff-actions">
        <button type="button" class="primary" @click="emit('logout')">退出登录</button>
        <button type="button" class="staff-link" @click="emit('back')">返回首页</button>
      </footer>
    </section>
  </main>
</template>

<style scoped>
.staff-shell { min-height: 100svh; display: grid; place-items: center; padding: clamp(20px, 4vw, 60px); background: linear-gradient(135deg, #eef4ff 0%, #f6f8fd 50%, #f1f6fb 100%); }
.staff-card { width: min(100%, 560px); background: #fff; border: 1px solid #e3ebf7; border-radius: 16px; padding: clamp(24px, 4vw, 40px); box-shadow: 0 28px 70px #2b4a7a24; }
.staff-head { display: flex; align-items: center; gap: 16px; padding-bottom: 18px; border-bottom: 1px solid var(--line); }
.staff-avatar { width: 52px; height: 52px; border-radius: 50%; display: grid; place-items: center; background: var(--navy); color: #e9b88c; font: 600 24px Georgia, serif; flex: none; }
.staff-head h1 { font: 700 clamp(1.4rem, 2.4vw, 1.9rem)/1.3 var(--serif); }
.staff-who { color: var(--ink); font-weight: 600; margin-top: 4px; }
.staff-who span { color: var(--muted); font-weight: 400; font-size: .82rem; margin-left: 6px; }
.staff-block { padding: 20px 0 6px; }
.staff-block h2 { font: 650 1.05rem/1.4 var(--serif); margin-bottom: 10px; }
.staff-note { color: #4b5b66; font-size: .9rem; line-height: 1.8; }
.staff-note code { background: #eef1ee; border-radius: 4px; padding: 1px 6px; font-size: .82rem; }
.dept-list { list-style: none; display: flex; flex-wrap: wrap; gap: 8px; padding: 0; margin: 0 0 14px; }
.dept-list li { background: #e9efe8; color: #2f5a37; border: 1px solid #cddfc9; border-radius: 999px; padding: 5px 14px; font-size: .86rem; font-weight: 600; }
.muted { color: var(--muted); }
.staff-actions { display: flex; align-items: center; gap: 14px; margin-top: 26px; padding-top: 18px; border-top: 1px solid #ececea; }
.staff-link { background: none; border: 0; color: var(--muted); font-size: .86rem; text-decoration: underline; }
@media (max-width: 520px) { .staff-head { gap: 12px; } .staff-avatar { width: 44px; height: 44px; font-size: 20px; } }
</style>
