<script setup>
import { computed } from 'vue'
const props = defineProps({ item: { type: Object, required: true }, busy: Boolean, historical: Boolean })
defineEmits(['choose', 'transfer', 'vote'])
const resultNames = { ANSWERED: '已回答', CLARIFY: '需要补充', NO_EVIDENCE: '资料不足', OUT_OF_SCOPE: '超出服务范围', CONFLICT: '资料存在分歧', UNAVAILABLE: '知识服务暂不可用' }
const votes = { HELPFUL: '有帮助', INCOMPLETE: '信息不全', INCORRECT: '内容有误' }
const transferText = computed(() => props.item.contextQuestion && props.item.text !== props.item.contextQuestion
  ? props.item.contextQuestion + '（' + props.item.text + '）' : props.item.text)
const timeFormat = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'short', timeStyle: 'short' })
</script>

<template>
  <article class="reply chat-reply">
    <div class="meta"><small>{{ resultNames[item.kind] }}</small><time :datetime="item.answeredAt">{{ timeFormat.format(new Date(item.answeredAt)) }}</time></div>
    <h2>{{ transferText }}</h2>
    <p>{{ item.answer }}</p>
    <dl v-if="item.evidence" class="citation">
      <div><dt>{{ historical ? '答复时引用' : '资料来源' }}</dt><dd>{{ item.evidence.title }}</dd></div>
      <div><dt>版本</dt><dd>{{ item.evidence.version }}</dd></div>
      <div><dt>适用范围</dt><dd>{{ item.evidence.scope }}</dd></div>
    </dl>
    <div v-if="item.contextQuestion" class="choices"><span>{{ item.kind === 'CLARIFY' ? '选择校区' : '更正校区' }}</span>
      <button v-for="campus in ['东校区','西校区']" :key="campus" :disabled="busy || campus === item.evidence?.scope" @click="$emit('choose', campus, item.id)">{{ campus }}</button>
    </div>
    <div v-if="item.evidence" class="choices"><span>回答反馈</span>
      <button v-for="(label, value) in votes" :key="value" :aria-pressed="item.feedback === value" :disabled="busy" @click="$emit('vote', item, value)">{{ label }}</button>
    </div>
    <button v-else class="link" :disabled="busy" @click="$emit('transfer', transferText)">转人工咨询 →</button>
  </article>
</template>

<style scoped>
.meta,.choices,.citation { display:flex; align-items:baseline; flex-wrap:wrap; gap:8px 16px }
.meta { justify-content:space-between; margin-bottom:10px }
time,.choices span,dt { font-size:.83rem; color:#62717f }
.citation { margin:16px 0; padding:12px 16px; background:#edf2f6; border-left:3px solid #507190 }
.citation div { display:flex; align-items:baseline; gap:8px } dd { margin:0; font-size:.9rem }
.choices { margin-top:12px; gap:8px }.choices button { border:1px solid #c7d1da; background:white; color:#223e54; border-radius:6px; padding:4px 10px }.choices button[aria-pressed=true] { background:#223e54; color:white }
</style>
