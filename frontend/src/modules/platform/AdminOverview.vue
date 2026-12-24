<script setup>
import { computed, onMounted, ref } from 'vue'
import { adminApi } from './module.js'

const props = defineProps({ identity: Object })
const emit = defineEmits(['navigate', 'create'])

const data = ref(null), loading = ref(true), error = ref('')
const roleMeta = {
  STAFF: { label: '知识维护', color: '#477df5' },
  AGENT: { label: '人工客服', color: '#18a998' },
  ADMIN: { label: '系统管理员', color: '#8366e8' }
}
const ACTION_LABELS = {
  LOGIN_SUCCESS: '登录成功', LOGIN_FAILED: '登录失败', LOGOUT: '退出登录', STUDENT_REGISTERED: '学生注册',
  ACCESS_DENIED: '越权访问被拒绝', STAFF_ACCOUNT_CREATED: '新建工作人员账号', STAFF_ACCOUNT_UPDATED: '更新工作人员账号',
  KNOWLEDGE_CREATED: '新建知识草稿', KNOWLEDGE_DRAFT_UPDATED: '修改知识草稿', KNOWLEDGE_SUBMITTED: '提交知识审核',
  KNOWLEDGE_WITHDRAWN: '撤回知识送审', KNOWLEDGE_APPROVED: '审核通过并发布', KNOWLEDGE_REJECTED: '审核驳回',
  KNOWLEDGE_OFFLINED: '下架知识条目', KNOWLEDGE_EXPIRED: '知识到期自动下架', KNOWLEDGE_REVIEW: '知识审核被拦截',
  TICKET_CREATED: '学生提交咨询', TICKET_ACCEPTED: '客服受理咨询', TICKET_REPLIED: '客服回复咨询',
  TICKET_MESSAGE_SENT: '补充咨询消息', TICKET_CLOSED: '学生确认关闭咨询', TICKET_REOPENED: '学生重新开启咨询',
  TICKET_WITHDRAWN: '学生撤销咨询', AUDIT_RETENTION_CLEANED: '清理过期审计'
}
const greeting = computed(() => {
  const hour = new Date().getHours()
  if (hour < 6) return '夜深了'
  if (hour < 12) return '上午好'
  if (hour < 14) return '中午好'
  if (hour < 18) return '下午好'
  return '晚上好'
})
const generatedLabel = computed(() => {
  if (!data.value?.generatedAt) return ''
  const now = new Date()
  const stamp = new Date(data.value.generatedAt)
  const sameDay = now.toDateString() === stamp.toDateString()
  const time = stamp.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit', hour12: false })
  return sameDay ? `今天 ${time}` : stamp.toLocaleString('zh-CN', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit', hour12: false })
})

const roleRows = computed(() => Object.entries(roleMeta).map(([key, meta]) => ({
  key, ...meta, active: Number(data.value?.staff.byRole?.[key] || 0)
})))
const coverageRows = computed(() => Object.entries(data.value?.staff.coverage || {}).map(([name, count]) => ({
  name, count: Number(count || 0)
})))
const coveredDepartments = computed(() => coverageRows.value.filter(item => item.count > 0).length)
const enabledRate = computed(() => {
  const total = data.value?.staff.total || 0
  return total ? Math.round((data.value.staff.enabled / total) * 100) : 0
})
const donutStyle = computed(() => {
  const rows = roleRows.value.filter(item => item.active > 0)
  const total = rows.reduce((sum, item) => sum + item.active, 0)
  if (!total) return { background: 'conic-gradient(#e8effb 0deg 360deg)' }
  let cursor = 0
  const stops = rows.map(item => {
    const start = cursor
    cursor += item.active / total * 360
    return `${item.color} ${start}deg ${cursor}deg`
  })
  return { background: `conic-gradient(${stops.join(', ')})` }
})
const issueCount = computed(() => Number(data.value?.audit.denied || 0) + Number(data.value?.audit.failed || 0))
const maxTrend = computed(() => Math.max(1, ...(data.value?.audit.trend || []).map(item => Number(item.total || 0))))
const weekday = new Intl.DateTimeFormat('zh-CN', { weekday: 'short' })
const trend = computed(() => (data.value?.audit.trend || []).map(item => {
  const date = new Date(`${item.date}T00:00:00`)
  const total = Number(item.total || 0), issues = Math.min(total, Number(item.issues || 0))
  return {
    ...item, total, issues, ok: total - issues, short: `${date.getMonth() + 1}/${date.getDate()}`,
    weekday: weekday.format(date).replace('周', ''),
    height: total ? Math.max(6, (total / maxTrend.value) * 100) : 0,
    okHeight: Math.max(0, ((total - issues) / maxTrend.value) * 100),
    badHeight: Math.max(0, (issues / maxTrend.value) * 100)
  }
}))

function formatTime(value) {
  if (!value) return '—'
  return new Date(value).toLocaleString('zh-CN', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit', hour12: false })
}
function actionLabel(action) {
  return ACTION_LABELS[action] || action || '审计事件'
}
function roleLabel(role) {
  return roleMeta[role]?.label || role || ''
}
function openAudit(result = '') {
  emit('navigate', { tab: 'audit', ...(result ? { result } : {}) })
}
async function load() {
  loading.value = true
  error.value = ''
  try {
    data.value = await adminApi.overview()
  } catch (e) {
    error.value = e.message || '读取系统概览失败，请稍后重试。'
  } finally {
    loading.value = false
  }
}
onMounted(load)
</script>

<template>
  <section class="overview">
    <div v-if="error" class="load-error" role="alert">
      <span>{{ error }}</span>
      <button type="button" @click="load">重新加载</button>
    </div>

    <div v-if="loading && !data" class="skeleton-grid" aria-label="正在加载管理概览">
      <div class="skeleton hero-skeleton"></div>
      <div v-for="item in 4" :key="item" class="skeleton kpi-skeleton"></div>
    </div>

    <template v-else-if="data">
      <section class="hero-card">
        <span class="hero-orbit orbit-one" aria-hidden="true"></span>
        <span class="hero-orbit orbit-two" aria-hidden="true"></span>
        <div class="hero-copy">
          <p class="eyebrow"><span aria-hidden="true"></span>ADMIN OVERVIEW · 系统治理驾驶舱</p>
          <h1>{{ greeting }}，{{ identity?.name || '管理员' }}</h1>
          <p class="hero-lead">账号、权限与审计集中在这里。先看运行态势，再处理需要关注的账号与事件，让每一次授权都有依据、每一项操作都有留痕。</p>
          <div class="hero-actions">
            <button class="cta cta-primary" type="button" @click="emit('create')">
              <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 5v14M5 12h14"/></svg>
              新建工作人员账号
            </button>
            <button class="cta cta-quiet" type="button" @click="openAudit()">
              查看审计事件
              <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 12h14M13 6l6 6-6 6"/></svg>
            </button>
          </div>
        </div>
        <div class="hero-emblem" aria-hidden="true">
          <span class="emblem-ring ring-a"></span>
          <span class="emblem-ring ring-b"></span>
          <div class="emblem-core">
            <svg viewBox="0 0 24 24"><path d="M12 3 4.8 6v5.6c0 4.2 2.9 7.6 7.2 9.4 4.3-1.8 7.2-5.2 7.2-9.4V6L12 3Z"/><path d="m8.8 12 2.2 2.2 4.3-4.6"/></svg>
          </div>
          <span class="emblem-tag tag-left"><i></i>最小权限</span>
          <span class="emblem-tag tag-right"><i></i>全程留痕</span>
        </div>
      </section>

      <div class="freshness"><span><i></i>数据已同步</span><small>{{ generatedLabel }}</small></div>

      <section class="kpi-grid" aria-label="管理关键指标">
        <article class="kpi kpi-blue">
          <div class="kpi-head"><span class="kpi-icon"><svg viewBox="0 0 24 24"><path d="M16 20v-1.5a4 4 0 0 0-4-4H7a4 4 0 0 0-4 4V20M9.5 11a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7ZM16 4.3a3.5 3.5 0 0 1 0 6.8M20 20v-1.5a4 4 0 0 0-2.8-3.8"/></svg></span><span class="kpi-tag">账号</span></div>
          <p class="kpi-number">{{ data.staff.enabled }}<small> / {{ data.staff.total }} 个</small></p>
          <h2>启用中的工作人员账号</h2>
          <p class="kpi-note">{{ data.staff.disabled ? `另有 ${data.staff.disabled} 个账号已停用` : `全部账号均已启用 · 启用率 ${enabledRate}%` }}</p>
        </article>
        <article class="kpi kpi-violet">
          <div class="kpi-head"><span class="kpi-icon"><svg viewBox="0 0 24 24"><path d="M3 12h4l2.2-5.2 4.2 11L15.8 12H21M4 4v16M20 4v16"/></svg></span><span class="kpi-tag">近 7 天</span></div>
          <p class="kpi-number">{{ data.audit.last7Days }}<small> 条</small></p>
          <h2>审计事件</h2>
          <p class="kpi-note">累计 {{ data.audit.total }} 条操作留痕 · 成功 {{ data.audit.success }} 条</p>
        </article>
        <article class="kpi" :class="issueCount ? 'kpi-amber' : 'kpi-mint'">
          <div class="kpi-head"><span class="kpi-icon"><svg viewBox="0 0 24 24"><path d="M12 8v5M12 16.5h.01M10.3 4.3 2.8 17.2A2 2 0 0 0 4.5 20h15a2 2 0 0 0 1.7-2.8L13.7 4.3a2 2 0 0 0-3.4 0Z"/></svg></span><span class="kpi-tag">{{ issueCount ? '需关注' : '运行平稳' }}</span></div>
          <p class="kpi-number">{{ issueCount }}<small> 条</small></p>
          <h2>越权拒绝与失败事件</h2>
          <p class="kpi-note">越权拒绝 {{ data.audit.denied }} 条 · 操作失败 {{ data.audit.failed }} 条</p>
        </article>
        <article class="kpi kpi-green">
          <div class="kpi-head"><span class="kpi-icon"><svg viewBox="0 0 24 24"><path d="M12 3 4.8 6v5.6c0 4.2 2.9 7.6 7.2 9.4 4.3-1.8 7.2-5.2 7.2-9.4V6L12 3Z"/><path d="M8.8 12.2h6.4M12 9v6.4"/></svg></span><span class="kpi-tag">合规</span></div>
          <p class="kpi-number">{{ data.retentionDays }}<small> 天</small></p>
          <h2>审计事件保留期</h2>
          <p class="kpi-note">每日自动清理过期事件，可手动执行保留策略</p>
        </article>
      </section>

      <section class="insight-grid">
        <article class="panel trend-panel">
          <header class="panel-head">
            <div><p class="panel-kicker">AUDIT ACTIVITY</p><h2>近 7 天审计趋势</h2></div>
            <div class="legend"><span><i class="legend-ok"></i>成功</span><span><i class="legend-bad"></i>拒绝 / 失败</span></div>
          </header>
          <div class="chart" role="img" :aria-label="`近 7 天共 ${data.audit.last7Days} 条审计事件，其中异常 ${data.audit.trend.reduce((s, d) => s + d.issues, 0)} 条`">
            <div v-for="item in trend" :key="item.date" class="chart-col">
              <span class="chart-value" :class="{ muted: !item.total }">{{ item.total }}</span>
              <div class="chart-track"><span v-if="item.badHeight" class="bar-bad" :style="{ height: item.badHeight + '%' }"></span><span v-if="item.okHeight" class="bar-ok" :style="{ height: item.okHeight + '%' }"></span></div>
              <span class="chart-day">{{ item.short }}</span><small>周{{ item.weekday }}</small>
            </div>
          </div>
          <footer class="panel-foot"><span><i></i>审计事件按发生时间统计</span><span>最后同步 {{ generatedLabel }}</span></footer>
        </article>

        <article class="panel role-panel">
          <header class="panel-head">
            <div><p class="panel-kicker">ACCESS CONTROL</p><h2>账号与权限分布</h2></div>
            <button class="text-link" type="button" @click="emit('navigate', { tab: 'staff' })">管理账号 →</button>
          </header>
          <div class="role-summary">
            <div class="donut" :style="donutStyle" role="img" :aria-label="`${data.staff.enabled} 个启用账号按角色分布`"><div><strong>{{ data.staff.enabled }}</strong><small>启用中</small></div></div>
            <div class="role-list">
              <div v-for="row in roleRows" :key="row.key" class="role-row">
                <i :style="{ background: row.color }"></i><span>{{ row.label }}</span><strong>{{ row.active }}<small> 个</small></strong>
              </div>
              <p v-if="data.staff.disabled" class="disabled-note">另有 {{ data.staff.disabled }} 个账号已停用，不在环形统计内。</p>
            </div>
          </div>
          <div class="coverage-head"><h3>部门客服覆盖</h3><span :class="{ warning: coveredDepartments < coverageRows.length }">{{ coveredDepartments }} / {{ coverageRows.length }} 个部门已授权</span></div>
          <div class="coverage-list">
            <div v-for="row in coverageRows" :key="row.name" class="coverage-chip" :class="{ uncovered: !row.count }">
              <span>{{ row.name }}</span><strong>{{ row.count ? `${row.count} 人` : '待授权' }}</strong>
            </div>
          </div>
        </article>
      </section>

      <section class="bottom-grid">
        <article class="panel alerts-panel">
          <header class="panel-head">
            <div><p class="panel-kicker">SECURITY SIGNALS</p><h2>需要关注</h2></div>
            <button class="text-link" type="button" @click="openAudit()">全部审计 →</button>
          </header>
          <div v-if="!data.audit.recentAlerts.length" class="quiet-state">
            <span class="quiet-icon"><svg viewBox="0 0 24 24"><path d="M12 3 4.8 6v5.6c0 4.2 2.9 7.6 7.2 9.4 4.3-1.8 7.2-5.2 7.2-9.4V6L12 3Z"/><path d="m8.8 12 2.2 2.2 4.3-4.6"/></svg></span>
            <div><strong>当前没有拒绝或失败事件</strong><p>系统会持续记录登录失败、越权拒绝与异常操作，出现风险信号后将在这里提示。</p></div>
          </div>
          <div v-else class="alert-list">
            <button v-for="event in data.audit.recentAlerts" :key="event.id" class="alert-row" type="button" @click="openAudit(event.result)">
              <span class="alert-mark" :data-result="event.result">!</span>
              <span class="alert-copy">
                <span class="alert-title"><strong>{{ actionLabel(event.action) }}</strong><em :data-result="event.result">{{ event.result === 'DENIED' ? '越权拒绝' : '失败' }}</em><code>{{ event.action }}</code></span>
                <span class="alert-desc">{{ event.actorName || '未知主体' }} · {{ event.reason || event.targetId || '未提供补充说明' }}</span>
              </span>
              <time>{{ formatTime(event.occurredAt) }}</time>
              <svg class="row-arrow" viewBox="0 0 24 24" aria-hidden="true"><path d="M9 5l7 7-7 7"/></svg>
            </button>
          </div>
          <footer class="top-actions" v-if="data.audit.topActions.length">
            <p>近 30 天高频审计动作</p>
            <div class="action-chips"><span v-for="item in data.audit.topActions.slice(0, 6)" :key="item.action"><b>{{ actionLabel(item.action) }}</b>{{ item.total }}</span></div>
          </footer>
        </article>

        <div class="side-stack">
          <article class="panel snapshot-panel">
            <header class="panel-head">
              <div><p class="panel-kicker">PLATFORM SNAPSHOT</p><h2>平台数据速览</h2></div>
              <span class="read-only">只读</span>
            </header>
            <div class="snapshot-list">
              <div><span class="snap-icon snap-blue"><svg viewBox="0 0 24 24"><path d="M3 9 12 4l9 5-9 5-9-5ZM6.5 11.5V16c2.9 2.3 8.1 2.3 11 0v-4.5M21 9v6"/></svg></span><span><small>学生账号</small><strong>{{ data.students }}<em> 人</em></strong></span></div>
              <div><span class="snap-icon snap-teal"><svg viewBox="0 0 24 24"><path d="M5 4.5A2.5 2.5 0 0 1 7.5 2H20v17H7.5A2.5 2.5 0 0 0 5 21.5V4.5ZM5 19a2.5 2.5 0 0 1 2.5-2.5H20M9 7h6M9 11h4"/></svg></span><span><small>已发布知识条目</small><strong>{{ data.publishedKnowledge }}<em> 条</em></strong></span></div>
              <div><span class="snap-icon snap-amber"><svg viewBox="0 0 24 24"><path d="M4 6.5A2.5 2.5 0 0 1 6.5 4h11A2.5 2.5 0 0 1 20 6.5v7a2.5 2.5 0 0 1-2.5 2.5H10l-4.5 3v-3H6.5A2.5 2.5 0 0 1 4 13.5v-7ZM8 9h8M8 12h5"/></svg></span><span><small>进行中的人工咨询</small><strong>{{ data.openTickets }}<em> 张</em></strong></span></div>
            </div>
            <p class="snapshot-note"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 3 4.8 6v5.6c0 4.2 2.9 7.6 7.2 9.4 4.3-1.8 7.2-5.2 7.2-9.4V6L12 3Z"/><path d="M12 9v4M12 16h.01"/></svg>仅展示汇总数据；系统管理员不会因此获得知识审核或工单处理权限。</p>
          </article>
          <article class="quick-card">
            <div><p class="panel-kicker">QUICK ACTIONS</p><h2>常用操作</h2></div>
            <div class="quick-grid">
              <button type="button" @click="emit('create')"><svg viewBox="0 0 24 24"><path d="M16 20v-1.5a4 4 0 0 0-4-4H7a4 4 0 0 0-4 4V20M9.5 11a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7ZM19 8v6M16 11h6"/></svg><span>新建账号</span></button>
              <button type="button" @click="emit('navigate', { tab: 'staff' })"><svg viewBox="0 0 24 24"><path d="M12 3 4.8 6v5.6c0 4.2 2.9 7.6 7.2 9.4 4.3-1.8 7.2-5.2 7.2-9.4V6L12 3Z"/><path d="M9 12h6M12 9v6"/></svg><span>账号权限</span></button>
              <button type="button" @click="openAudit()"><svg viewBox="0 0 24 24"><path d="M5 4h14v16H5zM8.5 8h7M8.5 12h7M8.5 16h4"/></svg><span>审计记录</span></button>
            </div>
          </article>
        </div>
      </section>
    </template>
  </section>
</template>

<style scoped>
.overview { display: flex; flex-direction: column; gap: 18px; min-width: 0; color: #1d3154; }
.load-error { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 11px 15px; border: 1px solid #f3c2bc; border-radius: 12px; background: #fff5f4; color: #9f2c22; font-size: .82rem; }
.load-error button { border: 0; border-radius: 7px; padding: 5px 10px; background: #fbe0dd; color: #9f2c22; font-weight: 650; }
.skeleton-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 16px; }
.skeleton { border-radius: 22px; background: linear-gradient(100deg, #eef4ff 30%, #f8fbff 48%, #eef4ff 66%); background-size: 250% 100%; animation: shimmer 1.6s linear infinite; }
.hero-skeleton { grid-column: 1 / -1; height: 260px; }
.kpi-skeleton { height: 170px; }
@keyframes shimmer { to { background-position: -250% 0; } }

.hero-card { position: relative; isolation: isolate; display: flex; align-items: center; justify-content: space-between; gap: 22px; min-height: 258px; overflow: hidden; padding: 34px clamp(24px, 3.5vw, 46px); border: 1px solid #dce9ff; border-radius: 28px; background: radial-gradient(circle at 86% 14%, #d7e8ffa8 0, transparent 34%), radial-gradient(circle at 8% 112%, #e7e2ffa1 0, transparent 35%), linear-gradient(126deg, #eef6ff 0%, #fbfdff 53%, #eaf3ff 100%); box-shadow: 0 20px 50px #3563b10d; }
.hero-card::after { content: ''; position: absolute; inset: 0; z-index: -1; opacity: .45; background-image: radial-gradient(#79a3ed65 1px, transparent 1px); background-size: 18px 18px; mask-image: linear-gradient(90deg, #000, transparent 60%); }
.hero-copy { position: relative; z-index: 2; max-width: 730px; }
.eyebrow,.panel-kicker { display: flex; align-items: center; gap: 8px; color: #3d70dd; font-size: .62rem; font-weight: 700; letter-spacing: .17em; }
.eyebrow span { width: 7px; height: 7px; border-radius: 50%; background: #25b28a; box-shadow: 0 0 0 4px #25b28a1f; }
.hero-copy h1 { margin-top: 13px; color: #172e55; font: 700 clamp(2rem, 3.2vw, 3.05rem)/1.25 var(--serif); letter-spacing: -.03em; }
.hero-lead { max-width: 620px; margin-top: 12px; color: #657a9c; font-size: .9rem; line-height: 1.9; }
.hero-actions { display: flex; flex-wrap: wrap; gap: 10px; margin-top: 22px; }
.cta { display: inline-flex; align-items: center; justify-content: center; gap: 8px; min-height: 42px; padding: 10px 18px; border-radius: 12px; font-size: .82rem; font-weight: 650; transition: transform .16s, box-shadow .16s, background .16s; }
.cta svg { width: 16px; height: 16px; fill: none; stroke: currentColor; stroke-width: 1.8; stroke-linecap: round; stroke-linejoin: round; }
.cta:hover { transform: translateY(-1px); }
.cta-primary { border: 1px solid #ffffff55; background: linear-gradient(118deg, #4c86fb, #3568ec); color: #fff; box-shadow: 0 11px 24px #3b6ef536, inset 0 1px 0 #ffffff3b; }
.cta-quiet { border: 1px solid #cbddf8; background: #ffffffc9; color: #355b9f; box-shadow: 0 6px 16px #325b9e0d; }
.cta-quiet:hover { background: #fff; }
.hero-emblem { position: relative; flex: none; width: 250px; height: 188px; margin-right: 10px; }
.emblem-ring { position: absolute; border: 1px solid #7ca7ef42; border-radius: 50%; }
.ring-a { inset: 7px 28px; box-shadow: 0 0 0 22px #c7dcff25, 0 0 0 45px #c7dcff16; }
.ring-b { width: 95px; height: 95px; top: 1px; right: 5px; border-style: dashed; border-color: #8eb2f56e; transform: rotate(15deg); }
.emblem-core { position: absolute; left: 50%; top: 48%; display: grid; place-items: center; width: 112px; height: 112px; border: 1px solid #ffffffb0; border-radius: 34px; background: linear-gradient(145deg, #8db8ff 0%, #3e78f3 55%, #3564df 100%); color: #fff; box-shadow: 0 23px 40px #3567d54a, inset 0 1px 0 #ffffff70; transform: translate(-50%, -50%) rotate(-6deg); }
.emblem-core svg { width: 56px; height: 56px; fill: none; stroke: currentColor; stroke-width: 1.4; stroke-linecap: round; stroke-linejoin: round; filter: drop-shadow(0 5px 7px #1d44944a); transform: rotate(6deg); }
.emblem-tag { position: absolute; display: inline-flex; align-items: center; gap: 6px; padding: 8px 12px; border: 1px solid #ffffffb8; border-radius: 10px; background: #fffffff0; color: #31558e; font-size: .67rem; font-weight: 650; white-space: nowrap; box-shadow: 0 9px 22px #2d5a9a1c; }
.emblem-tag i { width: 6px; height: 6px; border-radius: 50%; background: #20ae88; }
.tag-left { left: -5px; top: 32px; }.tag-right { right: -6px; bottom: 16px; }.tag-right i { background: #eead4a; }
.freshness { display: flex; align-items: center; gap: 10px; margin-top: -3px; padding: 0 5px; color: #8294b2; font-size: .7rem; }
.freshness span { display: inline-flex; align-items: center; gap: 6px; color: #3d8e7d; font-weight: 600; }.freshness i { width: 6px; height: 6px; border-radius: 50%; background: #2bb890; box-shadow: 0 0 0 3px #2bb8901d; }

.kpi-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 15px; }
.kpi { position: relative; overflow: hidden; padding: 19px 20px 18px; border: 1px solid #e2ebf8; border-radius: 20px; background: #fff; box-shadow: 0 12px 28px #2f55900a; }
.kpi::before { content: ''; position: absolute; left: 0; top: 0; width: 100%; height: 3px; background: var(--tone); opacity: .9; }
.kpi::after { content: ''; position: absolute; right: -18px; top: -22px; width: 112px; height: 112px; border-radius: 50%; background: var(--soft); opacity: .72; }
.kpi-blue { --tone: #4b82f7; --soft: #e5efff; }.kpi-violet { --tone: #8067e8; --soft: #eee9ff; }.kpi-amber { --tone: #f0a03e; --soft: #fff0dc; }.kpi-mint { --tone: #22ad8e; --soft: #dff7f1; }.kpi-green { --tone: #45aa80; --soft: #e2f5eb; }
.kpi-head { position: relative; z-index: 1; display: flex; align-items: center; justify-content: space-between; gap: 10px; }
.kpi-icon { display: grid; place-items: center; width: 36px; height: 36px; border-radius: 11px; background: var(--soft); color: var(--tone); }
.kpi-icon svg { width: 19px; height: 19px; fill: none; stroke: currentColor; stroke-width: 1.7; stroke-linecap: round; stroke-linejoin: round; }
.kpi-tag { position: absolute; right: 18px; top: 15px; transform: translate(50%, -50%); z-index: 2; padding: 4px 9px; border: 1px solid #ffffffa6; border-radius: 999px; background: #ffffff9c; color: var(--tone); font-size: .61rem; font-weight: 650; line-height: 1.25; letter-spacing: .03em; white-space: nowrap; }
.kpi-number { position: relative; z-index: 1; margin-top: 14px; color: #1a3159; font: 700 2.05rem/1.1 Georgia, 'Times New Roman', serif; letter-spacing: -.02em; }
.kpi-number small { color: #8093b1; font: 500 .69rem/1.3 'Segoe UI', sans-serif; letter-spacing: 0; }
.kpi h2 { position: relative; z-index: 1; margin-top: 4px; color: #31496f; font-size: .83rem; font-weight: 650; }
.kpi-note { position: relative; z-index: 1; margin-top: 11px; padding-top: 10px; border-top: 1px dashed #e3ebf6; color: #8091ad; font-size: .68rem; line-height: 1.55; }

.insight-grid { display: grid; grid-template-columns: minmax(0, 1.18fr) minmax(330px, .82fr); gap: 15px; align-items: stretch; }
.panel { min-width: 0; padding: 23px 24px; border: 1px solid #e1eaf7; border-radius: 22px; background: #fff; box-shadow: 0 14px 34px #2e54900c; }
.panel-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; }
.panel-kicker { color: #8a9dbc; font-size: .55rem; letter-spacing: .16em; }.panel-head h2,.quick-card h2 { margin-top: 4px; color: #20395f; font: 700 1.12rem/1.4 var(--serif); }
.legend { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 12px; padding-top: 5px; color: #8494b0; font-size: .64rem; white-space: nowrap; }.legend span { display: inline-flex; align-items: center; gap: 5px; }.legend i { width: 7px; height: 7px; border-radius: 2px; }.legend-ok { background: #5d92fa; }.legend-bad { background: #f2ae55; }
.chart { display: flex; align-items: flex-end; justify-content: space-around; gap: 8px; height: 206px; margin-top: 16px; padding: 0 5px; }
.chart-col { display: flex; flex: 1; flex-direction: column; align-items: center; min-width: 0; height: 100%; }
.chart-value { height: 21px; color: #506b99; font: 650 .73rem/1.4 'Segoe UI', sans-serif; }.chart-value.muted { color: #b4c0d4; }
.chart-track { display: flex; flex-direction: column; justify-content: flex-end; width: 100%; max-width: 36px; height: 132px; overflow: hidden; border-radius: 9px 9px 6px 6px; background: linear-gradient(180deg, #f6f9ff, #eff5ff); }
.bar-ok,.bar-bad { display: block; width: 100%; flex: none; transition: height .35s ease; }.bar-ok { background: linear-gradient(180deg, #7daaff, #4f84f5); border-radius: 0 0 6px 6px; }.bar-bad { background: linear-gradient(180deg, #ffc977, #f1a33a); border-radius: 9px 9px 0 0; }.bar-bad + .bar-ok { border-radius: 0 0 6px 6px; }
.chart-day { margin-top: 8px; color: #536b92; font-size: .7rem; font-weight: 650; }.chart-col small { margin-top: 1px; color: #9aaac3; font-size: .59rem; }
.panel-foot { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 6px; margin-top: 14px; padding-top: 12px; border-top: 1px dashed #e6edf7; color: #93a2bb; font-size: .62rem; }.panel-foot span:first-child { display: inline-flex; align-items: center; gap: 6px; }.panel-foot i { width: 5px; height: 5px; border-radius: 50%; background: #7aa5f7; }
.text-link { flex: none; padding: 4px 0; border: 0; background: transparent; color: #3f71de; font-size: .72rem; font-weight: 650; }.text-link:hover { color: #2454c2; }
.role-summary { display: flex; align-items: center; gap: clamp(20px, 2.8vw, 38px); margin-top: 24px; }
.donut { position: relative; display: grid; place-items: center; flex: none; width: 116px; height: 116px; border-radius: 50%; box-shadow: 0 13px 27px #3158a61a; }
.donut::before { content: ''; position: absolute; inset: 12px; border-radius: 50%; background: #fff; }
.donut div { position: relative; z-index: 1; text-align: center; }.donut strong { display: block; color: #1f385f; font: 700 1.75rem/1.1 Georgia, serif; }.donut small { display: block; margin-top: 4px; color: #8b9cb8; font-size: .59rem; letter-spacing: .04em; }
.role-list { flex: 1; min-width: 0; display: grid; gap: 12px; }.role-row { display: flex; align-items: center; gap: 8px; color: #6b7f9f; font-size: .76rem; }.role-row i { width: 8px; height: 8px; border-radius: 3px; flex: none; }.role-row span { flex: 1; }.role-row strong { color: #243c63; font: 700 .9rem 'Segoe UI', sans-serif; }.role-row strong small { color: #8a9ab3; font-weight: 500; font-size: .63rem; }.disabled-note { margin-top: 3px; color: #9aabc4; font-size: .62rem; line-height: 1.55; }
.coverage-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-top: 26px; padding-top: 16px; border-top: 1px dashed #e4ecf7; }.coverage-head h3 { color: #405a82; font-size: .76rem; font-weight: 650; }.coverage-head span { color: #379981; font-size: .61rem; }.coverage-head span.warning { color: #c68524; }
.coverage-list { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; margin-top: 11px; }
.coverage-chip { display: flex; align-items: center; justify-content: space-between; gap: 8px; padding: 8px 10px; border: 1px solid #e5eefb; border-radius: 10px; background: #f8fbff; color: #667d9f; font-size: .66rem; }.coverage-chip strong { color: #337d6e; font-size: .62rem; white-space: nowrap; }.coverage-chip.uncovered { border-color: #f5e1c4; background: #fffaf2; }.coverage-chip.uncovered strong { color: #be7a19; }

.bottom-grid { display: grid; grid-template-columns: minmax(0, 1.28fr) minmax(300px, .72fr); gap: 15px; align-items: start; }
.side-stack { display: grid; gap: 15px; min-width: 0; }
.quiet-state { display: flex; align-items: center; gap: 13px; margin-top: 17px; padding: 18px; border: 1px solid #dcefe8; border-radius: 15px; background: linear-gradient(120deg, #f2fbf8, #f9fdfc); }.quiet-icon { display: grid; place-items: center; flex: none; width: 43px; height: 43px; border-radius: 13px; background: #def5ed; color: #27aa89; }.quiet-icon svg { width: 24px; height: 24px; fill: none; stroke: currentColor; stroke-width: 1.6; stroke-linecap: round; stroke-linejoin: round; }.quiet-state strong { color: #2a685a; font-size: .8rem; }.quiet-state p { margin-top: 4px; color: #759b90; font-size: .69rem; line-height: 1.65; }
.alert-list { display: grid; grid-template-columns: minmax(0, 1fr); gap: 8px; margin-top: 15px; }
.alert-row { display: flex; align-items: center; gap: 11px; width: 100%; min-width: 0; padding: 11px 11px; border: 1px solid #e8eef8; border-radius: 13px; background: #fbfdff; color: inherit; text-align: left; transition: border-color .15s, background .15s, transform .15s; }.alert-row:hover { border-color: #cbdaf2; background: #fff; transform: translateX(2px); }
.alert-mark { display: grid; place-items: center; flex: none; width: 30px; height: 30px; border-radius: 10px; background: #fff1dc; color: #c98222; font: 700 .82rem Georgia, serif; }.alert-mark[data-result="DENIED"] { background: #ffe9e5; color: #c35444; }
.alert-copy { display: flex; flex: 1; flex-direction: column; gap: 4px; min-width: 0; overflow: hidden; }
.alert-title { display: flex; flex-wrap: wrap; align-items: center; gap: 6px 8px; min-width: 0; max-width: 100%; }.alert-title strong { color: #31496d; font-size: .76rem; font-weight: 650; }.alert-title em { padding: 2px 7px; border-radius: 999px; background: #fff2dc; color: #ac6e17; font-size: .57rem; font-style: normal; font-weight: 650; }.alert-title em[data-result="DENIED"] { background: #ffebe7; color: #b24d3e; }.alert-title code { overflow: hidden; max-width: 260px; color: #93a3bb; font: .59rem ui-monospace, Consolas, monospace; text-overflow: ellipsis; white-space: nowrap; }.alert-desc { display: block; max-width: 100%; overflow: hidden; color: #8293ae; font-size: .66rem; line-height: 1.5; text-overflow: ellipsis; white-space: nowrap; }
.alert-row time { flex: none; color: #99a9c1; font-size: .62rem; white-space: nowrap; }.row-arrow { flex: none; width: 13px; height: 13px; fill: none; stroke: #a6b8d3; stroke-width: 1.8; stroke-linecap: round; stroke-linejoin: round; }
.top-actions { margin-top: 15px; padding-top: 13px; border-top: 1px dashed #e5edf8; }.top-actions p { color: #91a2bc; font-size: .63rem; }.action-chips { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 8px; }.action-chips span { display: inline-flex; align-items: center; gap: 7px; padding: 5px 8px; border-radius: 8px; background: #f5f9ff; color: #46699f; font: 650 .64rem 'Segoe UI', sans-serif; }.action-chips b { color: #7b92b5; font-weight: 500; }
.read-only { padding: 3px 8px; border: 1px solid #e3ecf8; border-radius: 999px; background: #f8fbff; color: #97a8c1; font-size: .58rem; }
.snapshot-list { display: grid; gap: 3px; margin-top: 14px; }.snapshot-list > div { display: flex; align-items: center; gap: 11px; padding: 9px 2px; }.snapshot-list > div + div { border-top: 1px solid #f0f4fb; }.snap-icon { display: grid; place-items: center; flex: none; width: 35px; height: 35px; border-radius: 11px; }.snap-icon svg { width: 18px; height: 18px; fill: none; stroke: currentColor; stroke-width: 1.6; stroke-linecap: round; stroke-linejoin: round; }.snap-blue { background: #eaf2ff; color: #4d82ee; }.snap-teal { background: #e7f8f3; color: #2ba98c; }.snap-amber { background: #fff3e1; color: #db9632; }.snapshot-list small { display: block; color: #8799b5; font-size: .66rem; line-height: 1.35; }.snapshot-list strong { display: block; margin-top: 2px; color: #29446c; font: 700 1.15rem/1.2 Georgia, serif; }.snapshot-list em { color: #8298ba; font: 500 .62rem 'Segoe UI', sans-serif; font-style: normal; }
.snapshot-note { display: flex; align-items: flex-start; gap: 6px; margin-top: 10px; padding: 9px 10px; border-radius: 9px; background: #f5f9ff; color: #8297b7; font-size: .62rem; line-height: 1.65; }.snapshot-note svg { flex: none; width: 13px; height: 13px; margin-top: 2px; fill: none; stroke: #6f92cb; stroke-width: 1.6; stroke-linecap: round; stroke-linejoin: round; }
.quick-card { padding: 20px 22px; border: 1px solid #dbe8ff; border-radius: 22px; background: radial-gradient(circle at 100% 0, #dfeaff, transparent 52%), linear-gradient(135deg, #f7faff, #edf5ff); box-shadow: 0 12px 28px #2e54900a; }.quick-card .panel-kicker { color: #6d8ec7; }
.quick-grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 8px; margin-top: 13px; }.quick-grid button { display: flex; flex-direction: column; align-items: center; gap: 7px; padding: 12px 4px; border: 1px solid #d6e4fb; border-radius: 12px; background: #ffffffb5; color: #4d6b9f; font-size: .68rem; font-weight: 600; transition: transform .15s, background .15s, box-shadow .15s; }.quick-grid button:hover { transform: translateY(-2px); background: #fff; box-shadow: 0 9px 19px #355f9e17; }.quick-grid svg { width: 19px; height: 19px; fill: none; stroke: #487ce6; stroke-width: 1.6; stroke-linecap: round; stroke-linejoin: round; }

@media (max-width: 1180px) { .kpi-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } .insight-grid,.bottom-grid { grid-template-columns: minmax(0, 1fr); } .side-stack { grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); } }
@media (max-width: 780px) { .hero-card { min-height: 0; padding: 26px 22px; } .hero-emblem { display: none; } .hero-copy h1 { font-size: 2.15rem; } .hero-lead { font-size: .82rem; } .hero-actions .cta { flex: 1; min-width: 144px; padding-inline: 12px; } .side-stack { grid-template-columns: minmax(0, 1fr); } .panel { padding: 19px 17px; border-radius: 18px; } .chart { gap: 3px; } .chart-track { max-width: 28px; } .role-summary { gap: 20px; } .legend { flex-direction: column; gap: 3px; } }
@media (max-width: 520px) { .kpi-grid { gap: 10px; } .kpi { padding: 15px 13px; border-radius: 16px; } .kpi-number { font-size: 1.72rem; } .kpi h2 { font-size: .75rem; } .kpi-note { font-size: .6rem; } .kpi-tag { display: none; } .chart { height: 188px; } .chart-value { font-size: .66rem; } .alert-title code { display: none; } .alert-row time { display: none; } .coverage-list { grid-template-columns: 1fr; } .role-summary { align-items: flex-start; } .donut { width: 100px; height: 100px; } }
@media (prefers-reduced-motion: reduce) { .skeleton { animation: none; } }
</style>
