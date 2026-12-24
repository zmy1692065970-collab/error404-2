<script setup>
import { computed, ref } from 'vue'
import { dayKey, statuses } from './agentDesk.js'
const props = defineProps({ tickets: Array, now: Number, departments: Array })
defineEmits(['browse'])
const period = ref(7), department = ref('')
const range = computed(() => {
  const date = new Date(props.now)
  date.setDate(date.getDate() - (period.value - 1))
  return { from: dayKey(date), to: dayKey(props.now), department: department.value }
})
const rows = computed(() => props.tickets.filter(t => {
  const date = dayKey(t.createdAt)
  return date >= range.value.from && date <= range.value.to && (!department.value || t.department === department.value)
}))
const closed = computed(() => rows.value.filter(t => t.status === '已关闭'))
const replied = computed(() => rows.value.filter(t => t.firstReplyAt))
const ratings = computed(() => rows.value.filter(t => t.rating))
const percent = (count, total) => total ? Math.round(count * 100 / total) + '%' : '—'
function duration(items, key) {
  if (!items.length) return '—'
  const minutes = items.reduce((sum,t) => sum + Math.max(0, Date.parse(t[key]) - Date.parse(t.createdAt)), 0) / items.length / 60000
  if (minutes < 1) return '不足 1 分钟'
  return minutes < 60 ? Math.round(minutes) + ' 分钟' : (minutes/60).toFixed(1) + ' 小时'
}
const metrics = computed(() => [
  ['咨询总量', rows.value.length, '已关闭 ' + closed.value.length + ' 单'],
  ['平均首次响应', duration(replied.value,'firstReplyAt'), '已回复过 ' + replied.value.length + ' 单'],
  ['平均解决用时', duration(closed.value,'updatedAt'), '已关闭 ' + closed.value.length + ' 单'],
  ['学生满意度', percent(ratings.value.filter(t=>t.rating>=4).length,ratings.value.length), '四星及以上 / 共 ' + ratings.value.length + ' 条评价']
])
const groups = computed(() => [
  { title:'部门咨询量', key:'department', values:department.value ? [department.value] : props.departments },
  { title:'处理进度', key:'status', values:statuses }
].map(group => ({ ...group, bars: group.values.map(name => ({name,count:rows.value.filter(t => t[group.key] === name).length})) })))
</script>
<template>
  <section class="surface controls">
    <div><button v-for="n in [1,7,30]" :key="n" :aria-pressed="period===n" @click="period=n">{{ n===1?'今日':'近 '+n+' 天' }}</button></div>
    <select v-model="department" aria-label="分析部门"><option value="">全部授权部门</option><option v-for="d in departments" :key="d">{{ d }}</option></select>
    <button class="link" @click="$emit('browse',range)">查看对应咨询单 →</button>
  </section>
  <div class="metrics">
    <section v-for="[label,value,hint] in metrics" class="surface" :key="label"><span>{{ label }}</span><strong>{{ value }}</strong><small>{{ hint }}</small></section>
  </div>
  <div class="charts">
    <section class="surface" v-for="group in groups" :key="group.key">
      <header><h2>{{ group.title }}</h2><small>共 {{ rows.length }} 单</small></header>
      <button v-for="bar in group.bars" :key="bar.name" class="bar" @click="$emit('browse',{...range,[group.key]:bar.name})">
        {{ bar.name }}<i><b :style="{width: percent(bar.count,rows.length) === '—' ? '0%' : percent(bar.count,rows.length)}"></b></i>{{ bar.count }} 单
      </button>
    </section>
  </div>
  <section class="surface ratings">
    <header><h2>学生评价分布</h2><small>仅统计已评价的咨询单</small></header>
    <div><span v-for="n in [5,4,3,2,1]" :key="n">{{ n }} 星 <b>{{ ratings.filter(t=>t.rating===n).length }}</b></span></div>
  </section>
  <p><small>统计区间 {{ range.from }} 至 {{ range.to }}，按当前承接部门归属。首次响应从提交算至首次客服回复，解决用时从提交算至学生确认关闭。暂无样本时显示「—」。</small></p>
</template>
<style scoped>
.controls,.controls div,.ratings div{display:flex;gap:10px;align-items:center;flex-wrap:wrap;justify-content:space-between}
.controls div button{border:0;background:#eff4ff;color:#3664c6;font-size:.88rem;padding:7px 14px;border-radius:9px}
.controls div button[aria-pressed=true]{color:white;background:linear-gradient(135deg,#3b6ef5,#5b86f7)}
.metrics,.charts{display:grid;gap:14px;margin:16px 0;grid-template-columns:repeat(4,minmax(0,1fr))}
.metrics span,.ratings span{font-size:.88rem;color:var(--muted)}
.metrics strong{display:block;font-size:clamp(1.15rem,1.6vw,1.7rem);margin:7px 0}
.charts{grid-template-columns:repeat(2,minmax(0,1fr))}
.bar{display:grid;width:100%;align-items:center;grid-template-columns:7rem 1fr auto;text-align:left;gap:10px;background:none;border:0;color:var(--ink);font-size:.86rem;padding:9px 0}
.bar:hover{color:var(--accent)}
i,b{display:block;border-radius:8px}i{background:#edf2fc}i b{height:8px;background:linear-gradient(90deg,#4778ff,#8a9fff)}
.ratings b{display:inline;color:var(--ink);margin-left:5px}p{margin-top:14px}
@media(max-width:1130px){.metrics{grid-template-columns:repeat(2,minmax(0,1fr))}.charts{grid-template-columns:100%}}
@media(max-width:490px){.controls div{gap:4px}.controls div button{padding:6px 9px}.bar{grid-template-columns:6.2rem 1fr auto}}
</style>
