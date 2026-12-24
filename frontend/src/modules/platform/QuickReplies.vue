<script setup>
import { ref } from 'vue'
import { phrases } from './agentDesk.js'
const props = defineProps({ custom: Array })
const emit = defineEmits(['save'])
const title = ref(''), body = ref(''), index = ref(-1)
function edit(i) {
  index.value = i
  title.value = props.custom[i]?.title || ''
  body.value = props.custom[i]?.body || ''
}
function save() {
  if (!title.value.trim() || !body.value.trim()) return
  const items = props.custom.slice()
  items[index.value < 0 ? items.length : index.value] = { title: title.value.trim(), body: body.value.trim() }
  emit('save', items, () => edit(-1))
}
function remove(i) {
  if (confirm('删除话术「' + props.custom[i].title + '」？')) {
    emit('save', props.custom.filter((_,j) => j !== i), () => {
      if (index.value === i) edit(-1)
      else if (index.value > i) index.value--
    })
  }
}
</script>
<template>
  <div class="library-grid">
    <form class="surface" @submit.prevent="save">
      <header><h2>{{ index < 0 ? '新增话术' : '编辑话术' }}</h2><button type="button" class="link" @click="edit(-1)">{{ index < 0 ? '清空' : '取消编辑' }}</button></header>
      <label>标题<input v-model="title" maxlength="24" required placeholder="例如：补卡办理指引"></label>
      <label>回复内容<textarea v-model="body" rows="6" required maxlength="1000" placeholder="填写可重复使用的回复，请勿包含学生个人信息。"></textarea></label>
      <footer><small>{{ body.length }} / 1000</small><button class="primary" :disabled="!title.trim() || !body.trim()">保存话术</button></footer>
    </form>
    <section class="surface">
      <h2>我的话术 · {{ custom.length }}</h2>
      <p v-if="!custom.length">保存后可在咨询单中一键插入。</p>
      <article v-for="(item,i) in custom" :key="i"><footer><b>{{ item.title }}</b><button class="link" @click="edit(i)">编辑</button><button class="link" @click="remove(i)">删除</button></footer><p>{{ item.body }}</p></article>
      <h2>常用话术</h2>
      <article v-for="item in phrases" :key="item.title"><b>{{ item.title }}</b><p>{{ item.body }}</p></article>
    </section>
  </div>
</template>
<style scoped>
.library-grid{display:grid;grid-template-columns:2fr 3fr;align-items:start;gap:16px}
label,article{display:block;margin:16px 0;font-size:.9rem}
input,textarea{width:100%;margin-top:5px;display:block}
footer{display:flex;align-items:center;gap:14px;justify-content:space-between}
b{flex:1}
p{color:var(--muted);font-size:.89rem;white-space:pre-wrap;margin-top:5px}
section h2:not(:first-child){border-top:1px solid var(--line);padding-top:18px;margin-top:20px}
@media(max-width:960px){.library-grid{grid-template-columns:100%}}
</style>
