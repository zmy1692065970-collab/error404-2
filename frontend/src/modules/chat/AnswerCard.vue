<script setup>
import { computed, ref, watch } from 'vue'
const props = defineProps({ item: { type: Object, required: true }, busy: Boolean, historical: Boolean })
const emit = defineEmits(['choose', 'transfer', 'vote', 'detail'])
const resultNames = { ANSWERED: '已回答', CLARIFY: '需要补充', NO_EVIDENCE: '资料不足', OUT_OF_SCOPE: '超出服务范围', CONFLICT: '资料存在分歧', UNAVAILABLE: '知识服务暂不可用' }
const votes = { HELPFUL: '有帮助', INCOMPLETE: '信息不全', INCORRECT: '内容有误' }
const transferText = computed(() => props.item.contextQuestion && props.item.text !== props.item.contextQuestion
  ? props.item.contextQuestion + '（' + props.item.text + '）' : props.item.text)
const timeFormat = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'short', timeStyle: 'short' })

const detail = ref(props.item.feedbackDetail || '')
const savedDetail = computed(() => props.item.feedbackDetail || '')
const detailChanged = computed(() => detail.value.trim() !== savedDetail.value)
watch(() => [props.item.id, props.item.feedbackDetail], () => {
  detail.value = props.item.feedbackDetail || ''
})
function submitDetail() {
  emit('detail', props.item, detail.value.trim())
}
</script>

<template>
  <article class="reply chat-reply">
    <div class="meta"><small>{{ item.streaming ? '正在生成答复' : resultNames[item.kind] }}</small><time v-if="!item.streaming" :datetime="item.answeredAt">{{ timeFormat.format(new Date(item.answeredAt)) }}</time></div>
    <h2>{{ transferText }}</h2>
    <p :aria-busy="item.streaming || undefined">{{ item.answer }}<span v-if="item.streaming" class="streaming-caret" aria-hidden="true">▍</span></p>
    <dl v-if="item.evidence" class="citation">
      <div><dt>{{ historical ? '答复时引用' : '资料来源' }}</dt><dd>{{ item.evidence.title }}</dd></div>
      <div><dt>版本</dt><dd>{{ item.evidence.version }}</dd></div>
      <div><dt>适用范围</dt><dd>{{ item.evidence.scope }}</dd></div>
    </dl>
    <div v-if="item.contextQuestion" class="choices"><span>{{ item.kind === 'CLARIFY' ? '选择校区' : '更正校区' }}</span>
      <button v-for="campus in ['东校区','西校区']" :key="campus" :disabled="busy || campus === item.evidence?.scope" @click="$emit('choose', campus, item.id)">{{ campus }}</button>
    </div>
    <div v-if="!item.streaming && item.evidence" class="feedback">
      <div class="choices"><span>回答反馈</span>
        <button v-for="(label, value) in votes" :key="value" :aria-pressed="item.feedback === value" :disabled="busy" @click="$emit('vote', item, value)">{{ label }}</button>
      </div>
      <div class="feedback-detail">
        <div class="detail-head">
          <label :for="'feedback-detail-' + item.id">补充说明 <small>选填</small></label>
          <span>{{ detail.length }}/300</span>
        </div>
        <textarea
          :id="'feedback-detail-' + item.id" v-model="detail" :disabled="busy" rows="2" maxlength="300"
          placeholder="可以写明具体哪里不清楚、缺少哪些信息，或哪句话有误。"
        ></textarea>
        <div class="detail-foot">
          <p v-if="!item.feedback">先选择上方反馈类型，再保存补充说明。</p>
          <p v-else>补充说明会随这条回答一起保存，仅用于改进答复。</p>
          <button type="button" class="save-detail" :disabled="busy || !item.feedback || !detailChanged" @click="submitDetail">保存补充说明</button>
        </div>
      </div>
    </div>
    <button v-else-if="!item.streaming" class="link" :disabled="busy" @click="$emit('transfer', transferText)">转人工咨询 →</button>
  </article>
</template>

<style scoped>
.meta,.choices,.citation { display:flex; align-items:baseline; flex-wrap:wrap; gap:8px 16px }
.meta { justify-content:space-between; margin-bottom:10px }
time,.choices span,dt { font-size:.83rem; color:#6b7c99 }
.citation { margin:16px 0; padding:12px 16px; background:#f4f8ff; border-left:3px solid #3b6ef5; border-radius:0 10px 10px 0 }
.citation div { display:flex; align-items:baseline; gap:8px } dd { margin:0; font-size:.9rem; color:#33446a }
.choices { margin-top:12px; gap:8px }.choices button { border:1px solid #d5e0f2; background:#fff; color:#3c4f76; border-radius:999px; padding:4px 12px; font-size:.84rem }.choices button:hover:enabled { border-color:#7ea6f8; background:#f4f8ff }.choices button[aria-pressed=true] { background:linear-gradient(135deg,#3b6ef5,#5b86f7); border-color:transparent; color:#fff }
.feedback { margin-top:14px; padding-top:14px; border-top:1px solid #eef2f9 }
.feedback .choices { margin-top:0 }
.feedback-detail { margin-top:12px; padding:12px 14px; background:#f8faff; border:1px solid #e2eaf7; border-radius:12px }
.detail-head { display:flex; align-items:baseline; justify-content:space-between; gap:10px; margin-bottom:8px }
.detail-head label { font-size:.83rem; font-weight:600; color:#44557a }
.detail-head label small { margin-left:4px; font-weight:400; color:#8b98b0 }
.detail-head>span { font-size:.72rem; color:#8b98b0 }
.feedback-detail textarea { width:100%; min-height:68px; resize:vertical; border:1px solid #d5e0f2; border-radius:8px; background:#fff; padding:9px 11px; color:#33446a; font-size:.84rem; line-height:1.65 }
.feedback-detail textarea:focus { outline:none; border-color:#7ea6f8; box-shadow:0 0 0 3px #3b6ef51a }
.detail-foot { display:flex; align-items:center; justify-content:space-between; flex-wrap:wrap; gap:8px 10px; margin-top:8px }
.detail-foot p { margin:0; font-size:.75rem; color:#8b98b0 }
.save-detail { border:1px solid #cbd9f3; background:#fff; color:#3b6ef5; border-radius:999px; padding:5px 14px; font-size:.8rem; font-weight:600; white-space:nowrap }
.save-detail:hover:enabled { background:#eef4ff; border-color:#9cb8f5 }
.streaming-caret { margin-left:2px; color:#3b6ef5; animation:caret-blink 1s steps(2, start) infinite }
@keyframes caret-blink { to { visibility:hidden } }
</style>
