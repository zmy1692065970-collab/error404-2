<script setup>
import { onMounted, ref } from 'vue'
import { assistTicket } from '../tickets/module.js'
const props = defineProps({ ticket: Object, writable: Boolean, draft: String })
const emit = defineEmits(['insert'])
const result = ref(null), pending = ref(false), error = ref(''), original = ref('')
async function generate(polish = false) {
  if (pending.value) return
  original.value = polish ? props.draft : ''
  pending.value = true
  error.value = ''
  try { result.value = await assistTicket(props.ticket.id, original.value) }
  catch (e) { error.value = e.message || '暂时无法生成，请稍后重试。' }
  finally { pending.value = false }
}
onMounted(() => generate())
</script>
<template>
  <section class="helper" aria-label="客服助手">
    <header><h2>AI 辅助</h2><button class="link" :disabled="pending" @click="generate()">重新生成</button></header>
    <p v-if="pending" role="status">正在整理对话并核对资料…</p>
    <p v-else-if="error" role="alert">{{ error }}</p>
    <template v-else-if="result">
      <small>{{ result.mode === '资料摘录' ? '模型未生成有效结果 · 离线摘录' : result.mode }} · {{ result.semantic ? '语义检索' : '关键词检索' }}</small>
      <h3>对话摘要</h3><p>{{ result.summary }}</p>
      <h3>回复建议</h3>
      <p v-if="result.reply" class="suggestion">{{ result.reply }}</p>
      <p v-else>暂无充分依据，请补充问题或向承接部门核实。</p>
      <small v-if="original && result.mode !== 'AI 润色'">未生成润色稿，原草稿已保留。</small>
      <div class="actions">
        <button v-if="result.reply" class="outline" :disabled="!writable || (result.mode === 'AI 润色' && draft !== original)" @click="emit('insert',result.reply,result.mode === 'AI 润色')">{{ result.mode === 'AI 润色' ? '替换原稿' : '插入草稿' }}</button>
        <button class="link" :disabled="!writable || !draft.trim()" @click="generate(true)">润色草稿</button>
      </div>
      <small>{{ writable ? '请核对资料后手动发送。' : '可回复时才能使用草稿。' }}</small>
      <h3>推荐知识 · {{ result.sources.length }}</h3>
      <details v-for="doc in result.sources" :key="doc.id">
        <summary>{{ doc.title }} · {{ doc.version }}</summary>
        <small>{{ doc.origin }} · {{ doc.scope }}</small><p>{{ doc.body }}</p>
        <button class="link" :disabled="!writable" @click="emit('insert',doc.body+'\n参考：《'+doc.title+'》 · '+doc.version)">引用资料</button>
      </details>
      <small v-if="!result.sources.length">没有匹配的有效发布资料。</small>
    </template>
  </section>
</template>
<style scoped>
.helper{overflow:auto;min-height:0;scrollbar-width:thin;font-size:.85rem;padding:0 4px 8px 0}
h3{margin:14px 0 5px;font-size:.9rem}
p{white-space:pre-wrap;color:#405679;line-height:1.75}
.suggestion{background:#eff5ff;border-radius:10px;padding:10px}
.actions{display:flex;gap:8px;align-items:center;flex-wrap:wrap;margin:10px 0}
details{padding:9px 0;border-top:1px solid var(--line)}
summary{cursor:pointer;color:#315ec6}
@media(max-width:1080px){.helper{max-height:440px}}
</style>
