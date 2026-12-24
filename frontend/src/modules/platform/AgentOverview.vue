<script setup>
import { computed } from 'vue'
import { weekCounts, formatTime, priorityOrder } from './agentDesk.js'
const props = defineProps({ tickets: Array, departments: Array, now: Number })
defineEmits(['browse', 'templates'])
const week = computed(() => weekCounts(props.tickets, props.now))
const peak = computed(() => Math.max(1, ...week.value.map(d => d.count)))
const metrics = computed(() => [
  ...['待受理', '处理中', '已回复'].map(status => ({ label: status, value: props.tickets.filter(t => t.status === status).length, filter: { status } })),
  { label: '今日新增', value: week.value[6].count, filter: { from: week.value[6].day, to: week.value[6].day } }
])
const paths = ['M4 5h16v15H4z M8 2v6m8-6v6M4 11h16', 'M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0M12 7v5l3 2', 'M3 4h18v13H9l-6 4z M8 10l3 3 5-5', 'M3 6h18v14H3z M8 3v5m8-5v5M9 14h6m-3-3v6']
const todo = computed(() => props.tickets.filter(t => ['待受理','处理中'].includes(t.status))
  .sort((a,b) => priorityOrder(a,b) || new Date(a.updatedAt || a.createdAt) - new Date(b.updatedAt || b.createdAt)).slice(0,5))
</script>
<template>
  <div class="metrics">
    <button class="surface metric" v-for="(m,i) in metrics" :key="m.label" @click="$emit('browse', m.filter)">
      <span>{{ m.label }}</span><strong>{{ m.value }}</strong>
      <svg viewBox="0 0 24 24" aria-hidden="true"><path :d="paths[i]"/></svg>
    </button>
  </div>
  <div class="overview">
    <section class="surface">
      <header><h2>近七天咨询趋势</h2><small>新增 {{ week.reduce((n,d) => n+d.count,0) }} 单</small></header>
      <div class="chart">
        <button v-for="d in week" :key="d.day" :title="d.day + ' 新增 ' + d.count + ' 单'" @click="$emit('browse',{from:d.day,to:d.day})">
          <b>{{ d.count }}</b><i :style="{height: (d.count / peak * 80 + 3) + 'px'}"></i>{{ d.day.slice(5).replace('-', '/') }}
        </button>
      </div>
    </section>
    <section class="surface">
      <header><h2>授权部门</h2><small>共 {{ tickets.length }} 单</small></header>
      <button class="dept" v-for="dept in departments" :key="dept" @click="$emit('browse',{department:dept})">
        {{ dept }}<span>{{ tickets.filter(t => t.department === dept).length }} 单　›</span>
      </button>
      <p v-if="!departments.length">请联系管理员分配承接部门。</p>
    </section>
    <section class="surface">
      <header><h2>待办咨询</h2><button class="link" @click="$emit('browse',{})">全部咨询单 →</button></header>
      <button v-for="t in todo" :key="t.id" class="row" @click="$emit('browse',{},t.id)"><small>{{ t.priority }} · {{ t.status }}</small><b>{{ t.text }}</b><small>{{ formatTime(t.updatedAt || t.createdAt) }}</small></button>
      <div v-if="!todo.length" class="empty"><strong>暂无待办咨询</strong><p>待受理和处理中的咨询会显示在这里。</p></div>
    </section>
    <section class="surface">
      <header><h2>最近动态</h2><button class="link" @click="$emit('templates')">快捷回复 →</button></header>
      <button class="row" v-for="t in tickets.slice(0,5)" :key="t.id" @click="$emit('browse',{},t.id)"><b>{{ t.department }} · {{ t.status }}</b><small>{{ formatTime(t.updatedAt || t.createdAt) }}</small></button>
      <div v-if="!tickets.length" class="empty"><strong>暂无咨询动态</strong><p>可以先准备常用的接待话术。</p></div>
    </section>
  </div>
</template>
<style scoped>
.metrics,.overview {display:grid;gap:16px;grid-template-columns:repeat(4,minmax(0,1fr))}
.metric {display:grid;grid-template-columns:1fr auto;align-items:center;text-align:left;color:var(--muted);font-size:.88rem}
.metric strong {grid-column:1;font:700 2rem/1.3 var(--serif);color:var(--ink)}
.metric svg {grid-area:1/2/3;width:42px;padding:10px;background:#edf3ff;border-radius:13px;color:#386cf3}
.metric:nth-child(2) svg {color:#8059df;background:#f2edff}
.metric:nth-child(3) svg {color:#178575;background:#e4f8f3}
.metric:hover {border-color:#90b2ff}
.overview {margin-top:16px;grid-template-columns:minmax(0,1.45fr) minmax(0,1fr)}
.chart {display:flex;height:154px;background:repeating-linear-gradient(to top,transparent 0 34px,#eef3fb 34px 35px)}
.chart button {flex:1;display:flex;flex-direction:column;justify-content:end;align-items:center;gap:5px;border:0;background:white;color:var(--muted);font-size:.76rem;padding:0;background-color:transparent}
.chart i {width:48%;max-width:42px;border-radius:6px 6px 2px 2px;background:linear-gradient(#7197ff,#3b6ef5)}
.chart button:hover,.dept:hover,.row:hover {background:#f4f8ff;color:var(--accent)}
.dept,.row {display:flex;align-items:center;justify-content:space-between;width:100%;gap:10px;padding:8px 0;border:0;background:transparent;color:var(--ink);font-size:.88rem}
.dept span {color:var(--accent)}
.row b {flex:1;text-align:left;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;font-weight:500}
@media(max-width:1080px){.metrics{grid-template-columns:repeat(2,1fr)}.overview{grid-template-columns:100%}}
@media(max-width:540px){.metrics{gap:8px}.metric svg{width:30px;padding:6px}.chart button{font-size:.68rem}}
</style>
