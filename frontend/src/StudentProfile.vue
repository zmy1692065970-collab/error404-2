<script setup>
import { reactive, ref, watch } from 'vue'

import { studentProfile } from './modules/platform/module.js'

const props = defineProps({
  profile: { type: Object, default: null },
  username: { type: String, required: true }
})
const emit = defineEmits(['saved'])

const blank = () => ({ name: '', studentNo: '', gender: '', grade: '', education: '', major: '', college: '' })
const form = reactive(blank())
const busy = ref(false)
const error = ref('')
const notice = ref('')
const genders = ['男', '女', '其他', '保密']
const educations = ['本科生', '研究生', '留学生', '其他']

function fill(profile) {
  for (const key of Object.keys(blank())) form[key] = profile?.[key] || ''
}
fill(props.profile)
watch(() => props.profile, fill)

async function save() {
  if (busy.value) return
  error.value = ''
  notice.value = ''
  const studentNo = form.studentNo.trim()
  if (studentNo && !/^[A-Za-z0-9-]+$/.test(studentNo)) {
    error.value = '学号只能包含字母、数字和短横线'
    return
  }
  busy.value = true
  try {
    const saved = await studentProfile.save({
      name: form.name.trim(),
      studentNo,
      gender: form.gender,
      grade: form.grade.trim(),
      education: form.education,
      major: form.major.trim(),
      college: form.college.trim()
    })
    fill(saved)
    emit('saved', saved)
    notice.value = '个人资料已保存，助手回答时会参考这些信息。'
  } catch (failure) {
    error.value = failure.message || '保存失败，请稍后重试。'
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="profile-page">
    <section class="profile-hero">
      <div class="profile-hero-copy">
        <p class="profile-kicker">个人资料</p>
        <h1>让阿问更懂<em>你</em></h1>
        <p class="profile-lead">填写姓名、学号和学籍信息，智能问答会把它当作你的提问背景，帮助判断适用的办法。资料不是回答依据，办事口径仍以知识库原文为准。</p>
      </div>
      <div class="profile-mark" aria-hidden="true">
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="8" r="4"/><path d="M4.5 20.5c.8-3.8 3.7-6 7.5-6s6.7 2.2 7.5 6"/></svg>
        <span>{{ (form.name || username || '师')[0] }}</span>
      </div>
    </section>

    <div class="profile-layout">
      <form class="profile-form" novalidate @submit.prevent="save">
        <header class="profile-form-head">
          <div>
            <p>学籍与身份信息</p>
            <h2>我的资料</h2>
          </div>
          <span class="profile-account">账号 <strong>{{ username }}</strong></span>
        </header>

        <div class="profile-grid">
          <label class="profile-field">
            <span>姓名</span>
            <input v-model="form.name" type="text" maxlength="32" :disabled="busy" placeholder="如：张三" autocomplete="name">
          </label>
          <label class="profile-field">
            <span>学号</span>
            <input v-model="form.studentNo" type="text" maxlength="24" :disabled="busy" placeholder="如：2024001234" autocomplete="off">
          </label>
          <label class="profile-field">
            <span>性别</span>
            <select v-model="form.gender" :disabled="busy">
              <option value="">请选择</option>
              <option v-for="item in genders" :key="item" :value="item">{{ item }}</option>
            </select>
          </label>
          <label class="profile-field">
            <span>年级</span>
            <input v-model="form.grade" type="text" maxlength="16" :disabled="busy" placeholder="如：2024级 或 大二">
          </label>
          <label class="profile-field">
            <span>学历层次</span>
            <select v-model="form.education" :disabled="busy">
              <option value="">请选择</option>
              <option v-for="item in educations" :key="item" :value="item">{{ item }}</option>
            </select>
          </label>
          <label class="profile-field">
            <span>专业</span>
            <input v-model="form.major" type="text" maxlength="40" :disabled="busy" placeholder="如：计算机科学与技术">
          </label>
          <label class="profile-field field-wide">
            <span>学院</span>
            <input v-model="form.college" type="text" maxlength="40" :disabled="busy" placeholder="如：信息科学与工程学院">
          </label>
        </div>

        <p v-if="error" role="alert" class="profile-error">{{ error }}</p>
        <p v-if="notice" role="status" class="profile-notice"><span aria-hidden="true">✓</span>{{ notice }}</p>

        <div class="profile-actions">
          <p>所有字段均为选填，可以随时回来修改。</p>
          <button type="submit" class="profile-save" :disabled="busy">{{ busy ? '正在保存…' : '保存个人资料' }}</button>
        </div>
      </form>

      <aside class="profile-side" aria-label="资料使用说明">
        <article class="side-card">
          <header><span class="side-spark" aria-hidden="true">✦</span><h2>助手如何使用这些信息</h2></header>
          <ul>
            <li>
              <strong>匹配适合你的政策</strong>
              <p>回答问题时会参考你的学历层次（本科生 / 研究生 / 留学生）、年级和专业，避免把不同身份适用的办法混在一起。</p>
            </li>
            <li>
              <strong>对话记忆只在当前对话</strong>
              <p>你在一次问答里补充的身份、校区、年级、专业等，只会记在这次对话里；开启新对话不会带入，也不会改写个人资料。</p>
            </li>
            <li>
              <strong>资料不是回答依据</strong>
              <p>政策和办事口径仍来自知识库原文；找不到足够依据时，助手会直接说明，不硬答。</p>
            </li>
          </ul>
        </article>
        <p class="side-tip">资料保存在你的账号下。填写“学历层次”能显著减少身份澄清的次数。</p>
      </aside>
    </div>
  </div>
</template>

<style scoped>
.profile-page { padding-top: clamp(18px, 2vw, 24px); }
.profile-hero { position: relative; isolation: isolate; overflow: hidden; display: flex; align-items: center; justify-content: space-between; gap: 28px; padding: clamp(26px, 2.8vw, 38px) clamp(26px, 3.3vw, 44px); border: 1px solid #d9e6fa; border-radius: 24px; background: radial-gradient(circle at 88% 8%, #c6dcff80 0%, transparent 36%), radial-gradient(circle at 10% 110%, #ddd5ff66 0%, transparent 32%), linear-gradient(120deg, #eff6ff 0%, #f9fbff 50%, #edf4ff 100%); box-shadow: 0 19px 42px #2d55a31c; }
.profile-hero-copy { min-width: 0; }
.profile-kicker { display: inline-flex; align-items: center; gap: 9px; margin: 0 0 7px; color: #3e6de3; font-size: .72rem; font-weight: 700; letter-spacing: .18em; }
.profile-kicker::before { content: ''; width: 16px; height: 1px; background: currentColor; opacity: .8; }
.profile-hero h1 { margin: 0; color: #142847; font: 700 clamp(2.05rem, 2.9vw, 2.8rem)/1.27 'Noto Serif CJK SC', 'Songti SC', 'STSong', 'SimSun', serif; letter-spacing: .015em; }
.profile-hero h1 em { color: #c57d1c; font-style: normal; }
.profile-lead { max-width: 46em; margin: 10px 0 0; color: #5b7092; font-size: .88rem; line-height: 1.75; }
.profile-mark { position: relative; display: grid; place-items: center; flex: none; width: 86px; height: 86px; border: 1px solid #d5e3f7; border-radius: 26px; color: #3f6ee5; background: #ffffffc9; box-shadow: 0 14px 28px #3259a81f; }
.profile-mark svg { width: 38px; height: 38px; }
.profile-mark span { position: absolute; right: -6px; bottom: -6px; display: grid; place-items: center; width: 32px; height: 32px; border-radius: 12px; background: linear-gradient(135deg, #ffdd9d, #ffad63); color: #263c61; font: 700 .95rem/1 'Noto Serif CJK SC', 'Songti SC', 'STSong', 'SimSun', serif; box-shadow: 0 6px 14px #07173530; }

.profile-layout { display: grid; grid-template-columns: minmax(0, 1.5fr) minmax(280px, .62fr); gap: 24px; align-items: start; margin-top: 22px; }
.profile-form, .side-card { border: 1px solid #e2eaf6; border-radius: 22px; background: #fff; box-shadow: 0 16px 44px #2a437014; }
.profile-form { padding: clamp(24px, 2.4vw, 32px); }
.profile-form-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 20px; padding-bottom: 16px; border-bottom: 1px solid #eef2f8; }
.profile-form-head p { margin: 0 0 4px; color: #3b6ef5; font-size: .7rem; font-weight: 700; letter-spacing: .14em; }
.profile-form-head h2 { margin: 0; color: #16233f; font: 650 clamp(1.2rem, 1.55vw, 1.42rem)/1.4 'Noto Serif CJK SC', 'Songti SC', 'STSong', 'SimSun', serif; }
.profile-account { flex: none; padding: 6px 12px; border: 1px solid #dae6ff; border-radius: 999px; background: #eff4ff; color: #5f79ad; font-size: .7rem; line-height: 1.4; white-space: nowrap; }
.profile-account strong { color: #2b55c8; font-weight: 650; }

.profile-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 16px 18px; }
.profile-field { display: flex; flex-direction: column; gap: 7px; min-width: 0; }
.profile-field.field-wide { grid-column: 1 / -1; }
.profile-field span { color: #2c3e5c; font-size: .84rem; font-weight: 650; }
.profile-field input, .profile-field select { width: 100%; min-width: 0; height: 42px; padding: 0 13px; border: 1px solid #d7e1f1; border-radius: 11px; background: #fbfcff; color: #1c2b4a; font-size: .87rem; transition: border-color .15s, box-shadow .15s, background .15s; }
.profile-field input::placeholder { color: #a7b2c6; }
.profile-field input:hover, .profile-field select:hover { border-color: #bccdeb; }
.profile-field input:focus, .profile-field select:focus { outline: none; border-color: #6b95fb; background: #fff; box-shadow: 0 0 0 3px #3b6ef521; }
.profile-field input:disabled, .profile-field select:disabled { opacity: .65; }

.profile-error { margin: 16px 0 0; padding: 10px 13px; border: 1px solid #f3c2bc; border-radius: 10px; background: #fff5f4; color: #b42318; font-size: .8rem; line-height: 1.55; }
.profile-notice { display: flex; align-items: center; gap: 8px; margin: 16px 0 0; padding: 10px 13px; border: 1px solid #c5e8d5; border-radius: 10px; background: #f0fbf5; color: #1c6b4b; font-size: .8rem; }
.profile-notice span { display: grid; place-items: center; flex: none; width: 18px; height: 18px; border-radius: 50%; background: #2f9e6a; color: #fff; font-size: .7rem; font-weight: 700; }
.profile-actions { display: flex; align-items: center; justify-content: space-between; gap: 16px; margin-top: 22px; padding-top: 18px; border-top: 1px solid #eef2f8; }
.profile-actions p { margin: 0; color: #8a98b2; font-size: .74rem; line-height: 1.6; }
.profile-save { flex: none; padding: 11px 24px; border: 0; border-radius: 11px; background: linear-gradient(135deg, #3b6ef5, #5b86f7); color: #fff; font-size: .88rem; font-weight: 650; box-shadow: 0 10px 22px #3b6ef547; transition: transform .15s, box-shadow .15s, filter .15s; }
.profile-save:hover:enabled { filter: brightness(1.04); transform: translateY(-1px); box-shadow: 0 12px 26px #3b6ef557; }
.profile-save:disabled { opacity: .6; box-shadow: none; }

.profile-side { display: flex; flex-direction: column; gap: 14px; min-width: 0; }
.side-card { padding: 24px 22px 20px; }
.side-card header { display: flex; align-items: center; gap: 10px; margin-bottom: 14px; padding-bottom: 13px; border-bottom: 1px solid #eef2f8; }
.side-spark { display: grid; place-items: center; flex: none; width: 28px; height: 28px; border: 1px solid #c9daf3; border-radius: 9px; background: #f4f8ff; color: #d29026; font-size: 14px; }
.side-card h2 { margin: 0; color: #1c2f50; font: 650 1.02rem/1.4 'Noto Serif CJK SC', 'Songti SC', 'STSong', 'SimSun', serif; }
.side-card ul { display: grid; gap: 15px; margin: 0; padding: 0; list-style: none; }
.side-card li { position: relative; padding-left: 13px; }
.side-card li::before { content: ''; position: absolute; left: 0; top: 7px; width: 4px; height: 4px; border-radius: 50%; background: #6b95fb; }
.side-card strong { display: block; margin-bottom: 3px; color: #2c3e5c; font-size: .84rem; font-weight: 650; }
.side-card p { margin: 0; color: #7c8aa6; font-size: .76rem; line-height: 1.72; }
.side-tip { margin: 0; padding: 12px 14px; border: 1px dashed #d9e5f8; border-radius: 12px; background: #f7faff; color: #6d82a5; font-size: .74rem; line-height: 1.65; }

@media (max-width: 980px) {
  .profile-layout { grid-template-columns: 1fr; }
  .profile-side { order: -1; }
}
@media (max-width: 640px) {
  .profile-hero { padding: 22px 20px; }
  .profile-mark { display: none; }
  .profile-grid { grid-template-columns: 1fr; }
  .profile-actions { align-items: flex-start; flex-direction: column; }
  .profile-save { width: 100%; }
}
</style>
