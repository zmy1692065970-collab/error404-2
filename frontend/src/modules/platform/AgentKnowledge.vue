<script setup>
import { computed, reactive, ref } from 'vue'
import { knowledgeDraft, proposeKnowledge } from '../tickets/module.js'
const props = defineProps({ ticket: Object, messages: Array, disabled: Boolean })
const categories = ['校园卡', '教务', '后勤', '学生事务', '其他']
const draft = ref(null), done = ref(null)
const loading = ref(false), submitting = ref(false), error = ref('')
const form = reactive({ title: '', category: '', body: '', applicability: '', sourceTitle: '', validTo: '' })
const answered = computed(() => (props.messages || []).some(m => m.authorKind === 'AGENT' && m.body && m.body.trim()))
const blocked = computed(() => props.ticket?.status === '已撤销')
const busy = computed(() => loading.value || submitting.value || props.disabled)
const invalidReason = computed(() => {
  const title = form.title.trim(), body = form.body.trim()
  if (title.length < 2 || title.length > 120) return '标题需为 2~120 个字符。'
  if (!categories.includes(form.category)) return '请选择分类。'
  if (body.length < 5) return '正文至少 5 个字符。'
  if (form.applicability.length > 60) return '适用对象不能超过 60 个字符。'
  if (props.ticket?.status === '已撤销') return '已撤销的咨询单不能整理进知识库。'
  if (draft.value?.validFrom && form.validTo && form.validTo < draft.value.validFrom) return '有效期不能早于今天。'
  return ''
})
const valid = computed(() => !invalidReason.value)
async function generate() {
  if (busy.value || !answered.value) return
  loading.value = true; error.value = ''; done.value = null
  try {
    const result = await knowledgeDraft(props.ticket.id)
    draft.value = result
    Object.assign(form, {
      title: result.title || '', category: result.category || '', body: result.body || '',
      applicability: result.applicability || '', sourceTitle: result.sourceTitle || '', validTo: ''
    })
  } catch (e) { error.value = e.message || '暂时无法生成初稿，请稍后重试。' }
  finally { loading.value = false }
}
function reset() { draft.value = null; done.value = null; error.value = '' }
async function submit() {
  if (!valid.value || busy.value) return
  submitting.value = true; error.value = ''
  try {
    done.value = await proposeKnowledge(props.ticket.id, {
      title: form.title.trim(), category: form.category, body: form.body.trim(),
      applicability: form.applicability.trim(), sourceTitle: form.sourceTitle.trim(),
      validTo: form.validTo || null
    })
    draft.value = null
  } catch (e) { error.value = e.message || '提交失败，请稍后重试。' }
  finally { submitting.value = false }
}
</script>
<template>
  <section class="know" aria-label="知识入库">
    <header><h2>知识入库</h2><button class="link" :disabled="busy || !answered || blocked" @click="generate">{{ draft ? '重新整理' : 'AI 整理' }}</button></header>
    <p class="hint">把这张咨询单的问题与人工答复整理成知识条目初稿，修改后申请入库；审核发布后，学生提问即可检索到。</p>
    <p v-if="blocked" class="warn">已撤销的咨询单不能整理进知识库。</p>
    <p v-else-if="!answered" class="warn">需要先人工回复学生，才能整理为知识条目。</p>
    <template v-else>
      <p v-if="!draft && !loading && !done" class="hint">点击“AI 整理”生成可编辑初稿。</p>
      <p v-if="loading" role="status">正在整理咨询单内容，请稍候…</p>
      <div v-if="error" class="alert" role="alert">{{ error }} <button class="link" @click="error=''">知道了</button></div>
      <template v-if="draft && !done">
        <small v-if="draft.mode" class="mode">{{ draft.mode }}</small>
        <label>标题<input v-model="form.title" maxlength="120" :disabled="busy"></label>
        <div class="pair">
          <label>分类<select v-model="form.category" :disabled="busy"><option v-for="c in categories" :key="c">{{ c }}</option></select></label>
          <label>有效期至<input type="date" v-model="form.validTo" :disabled="busy"></label>
        </div>
        <label>适用对象<input v-model="form.applicability" maxlength="60" :disabled="busy" placeholder="例如：全校学生"></label>
        <label>正文 <small>{{ form.body.length }} / 20000</small><textarea v-model="form.body" rows="8" maxlength="20000" :disabled="busy"></textarea></label>
        <small class="source">来源：{{ form.sourceTitle }}</small>
        <small v-if="invalidReason" class="warn">{{ invalidReason }}</small>
        <div class="actions">
          <button class="primary" :disabled="busy || !valid" @click="submit">{{ submitting ? '提交中…' : '申请入知识库' }}</button>
          <small>提交后进入“待审核”，由知识维护工作人员审核发布。</small>
        </div>
      </template>
      <div v-if="done" class="done" role="status">
        <strong>已提交审核</strong>
        <p>{{ done.code }} · {{ done.title }} — {{ done.status }}</p>
        <small>审核通过并发布后，学生端问答即可检索到该条目。</small>
        <button class="outline" :disabled="busy" @click="reset">继续整理新条目</button>
      </div>
    </template>
  </section>
</template>
<style scoped>
.know{overflow:auto;min-height:0;scrollbar-width:thin;font-size:.82rem;padding:0 4px 8px 0}
header{display:flex;align-items:center;justify-content:space-between;gap:8px}
h2{margin:0;font-size:.95rem}
.hint{color:#6b7f9f;line-height:1.65;margin:8px 0}
.warn{display:block;color:#98520a;background:#fff6e5;border-radius:8px;padding:7px 9px;line-height:1.6;margin:6px 0}
.mode{display:inline-block;color:#2758ae;background:#eaf2ff;border-radius:999px;padding:2px 8px;margin:4px 0 2px;font-size:.7rem}
label{display:block;margin:9px 0 4px;color:#3b547c;font-weight:600}
label small{float:right;color:#8da0bc;font-weight:400}
input,select,textarea{display:block;width:100%;margin-top:4px;border:1px solid #d4e0f2;border-radius:8px;background:#fbfdff;color:#203c66;font-size:.8rem;padding:7px 9px;font-family:inherit}
textarea{resize:vertical;min-height:120px;line-height:1.65}
input:disabled,select:disabled,textarea:disabled{background:#f1f5fb;color:#8396b4}
input:focus,select:focus,textarea:focus{outline:none;border-color:#73a0f2;background:#fff;box-shadow:0 0 0 3px #3b6ef51d}
.pair{display:grid;grid-template-columns:1fr 1fr;gap:8px}
.source{display:block;color:#7d91b1;line-height:1.6;margin:6px 0;word-break:break-all}
.actions{display:flex;flex-direction:column;align-items:flex-start;gap:6px;margin-top:10px}
.primary{padding:8px 15px;border:0;border-radius:9px;background:#3b6ef5;color:#fff;font-size:.82rem;font-weight:600;cursor:pointer}
.primary:disabled{opacity:.55;cursor:not-allowed}
.outline{padding:6px 11px;border:1px solid #cddcf3;border-radius:8px;background:#fff;color:#315fc6;font-size:.78rem;cursor:pointer}
.alert{margin:8px 0;padding:8px 10px;border-radius:8px;background:#fdeeee;color:#a3302a;line-height:1.6}
.done{display:flex;flex-direction:column;gap:6px;margin-top:12px;padding:12px;border:1px solid #cfe6d6;border-radius:11px;background:#f3fbf5;color:#255b3a}
.done p{margin:0;font-weight:600;color:#1e4c30;word-break:break-all}
.done small{color:#4d735b;line-height:1.6}
.done .outline{align-self:flex-start;margin-top:4px}
@media(max-width:1080px){.know{max-height:440px}}
</style>
