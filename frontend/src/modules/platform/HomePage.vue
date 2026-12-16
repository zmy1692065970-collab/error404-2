<script setup>
const emit = defineEmits(['login', 'admin'])

const topics = [
  { name: '校园卡', desc: '挂失与补卡', mark: '卡', tone: 'blue' },
  { name: '教务', desc: '在读证明申请', mark: '教', tone: 'violet' },
  { name: '后勤', desc: '宿舍设施报修', mark: '修', tone: 'green' },
  { name: '学生事务', desc: '学生证补办', mark: '证', tone: 'amber' },
  { name: '智能问答', desc: '多轮条件澄清', mark: '问', tone: 'sky' },
  { name: '证据引用', desc: '来源、版本与范围', mark: '引', tone: 'rose' },
  { name: '人工咨询', desc: '确认共享后提交', mark: '人', tone: 'teal' },
  { name: '知识治理', desc: '草稿、审核与发布', mark: '审', tone: 'indigo' },
  { name: '权限隔离', desc: '角色与部门范围', mark: '权', tone: 'slate' }
]

const services = [
  {
    title: '智能问答', owner: '学生端', mark: '答', tone: 'blue',
    desc: '用日常语言询问校园事务，回答带步骤、材料、适用范围与资料出处。',
    points: ['条件不足先澄清，可随时更正', '无依据、冲突时明确说明', '历史记录只对本人可见']
  },
  {
    title: '知识治理', owner: '工作人员', mark: '审', tone: 'indigo',
    desc: '工作人员编写与审核知识条目，发布后学生端立即检索到最新版本。',
    points: ['草稿、待审核、已发布、已下架', '同一账号不能审核自己提交的条目', '发布与下架全程留痕']
  },
  {
    title: '人工咨询', owner: '客服', mark: '接', tone: 'green',
    desc: '问卷解决不了时，确认共享范围并选择部门提交咨询单，由所属部门受理答复。',
    points: ['只共享学生勾选的问题与回答', '客服仅处理授权部门的咨询单', '学生确认解决才关闭']
  }
]

const steps = [
  { title: '登录', text: '学生与工作人员使用同一入口，角色与授权范围由服务端加载。' },
  { title: '提问', text: '先澄清会改变答案的条件，再从已审核发布的资料中检索。' },
  { title: '看依据', text: '每条确定回答展示来源、版本与适用范围，学生可自行核对。' },
  { title: '转人工', text: '无依据或未解决时，确认共享片段后提交咨询单并追踪进度。' }
]
</script>

<template>
  <div class="home">
    <header class="home-nav">
      <a class="brand" href="#top" @click.prevent>
        <span class="mark" aria-hidden="true"><i></i><i></i><i></i></span>
        <span class="brand-text">校园事务<small>服务台</small></span>
      </a>
      <nav class="nav-links" aria-label="页面导航">
        <a href="#services">服务能力</a>
        <a href="#topics">办理范围</a>
        <a href="#flow">办理流程</a>
        <a href="#about">关于</a>
      </nav>
      <div class="nav-actions">
        <button type="button" class="nav-ghost" @click="emit('admin')">工作人员入口</button>
        <button type="button" class="nav-login" @click="emit('login')">登录</button>
      </div>
    </header>

    <main id="top">
      <section class="hero">
        <div class="hero-copy">
          <p class="eyebrow">教学模拟 · 校园事务智能客服</p>
          <h1>陪伴你办好每一件校园事务的<br><span>智能问答</span>与人工接续</h1>
          <p class="lead">
            先查已审核发布的办事资料，再给出带来源与版本的指引；没有可靠依据就明确说明，并提供人工咨询入口。
          </p>

          <div id="topics" class="topic-grid" aria-label="首期办理范围">
            <div v-for="topic in topics" :key="topic.name" class="topic-tile">
              <span class="tile-mark" :class="topic.tone" aria-hidden="true">{{ topic.mark }}</span>
              <span class="tile-text"><b>{{ topic.name }}</b><small>{{ topic.desc }}</small></span>
            </div>
          </div>

          <div class="hero-cta">
            <button type="button" class="cta-primary" @click="emit('login')">立即登录<span aria-hidden="true">→</span></button>
            <a class="cta-link" href="#services">先看看能做什么</a>
          </div>
        </div>

        <div class="hero-visual" aria-hidden="true">
          <div class="visual-glow"></div>
          <article class="mock-card">
            <header><span class="mock-dot"></span>智能问答 · 示例</header>
            <p class="mock-q">校园卡丢了怎么办？</p>
            <div class="mock-a">
              <p>先通过校园卡服务入口办理挂失，防止卡片继续使用；随后查看补卡说明，核对所需证件和领卡方式。</p>
              <div class="mock-cite">来源 教学示例指南 · v1.0 · 适用范围：在校学生</div>
            </div>
            <footer>
              <span class="mock-pill good">有帮助</span>
              <span class="mock-pill">信息不全</span>
              <span class="mock-pill">内容有误</span>
            </footer>
          </article>
          <span class="float-chip chip-one">问题有依据</span>
          <span class="float-chip chip-two">无依据时转人工</span>
          <span class="float-chip chip-three">权限逐次校验</span>
        </div>
      </section>

      <section class="trust" aria-label="平台特性">
        <span>回答带来源与版本</span><i></i>
        <span>无依据不编造</span><i></i>
        <span>编辑与审核分离</span><i></i>
        <span>角色与部门权限校验</span><i></i>
        <span>学生确认才关闭</span><i></i>
        <span>教学模拟合成数据</span>
      </section>

      <section id="services" class="services">
        <header class="section-head">
          <p class="eyebrow">服务能力</p>
          <h2>三块能力，串起一次办事闭环</h2>
        </header>
        <div class="service-grid">
          <article v-for="service in services" :key="service.title" class="service-card">
            <div class="service-art" :class="service.tone"><span aria-hidden="true">{{ service.mark }}</span></div>
            <h3>{{ service.title }}<small>{{ service.owner }}</small></h3>
            <p>{{ service.desc }}</p>
            <ul>
              <li v-for="point in service.points" :key="point">{{ point }}</li>
            </ul>
          </article>
        </div>
      </section>

      <section id="flow" class="flow">
        <header class="section-head">
          <p class="eyebrow">办理流程</p>
          <h2>从提问到解决，四步闭环</h2>
        </header>
        <ol>
          <li v-for="(step, index) in steps" :key="step.title">
            <b><i aria-hidden="true">{{ index + 1 }}</i>{{ step.title }}</b>
            <span>{{ step.text }}</span>
          </li>
        </ol>
      </section>
    </main>

    <footer id="about" class="home-footer">
      <div class="brand footer-brand">
        <span class="mark" aria-hidden="true"><i></i><i></i><i></i></span>
        <span class="brand-text">校园事务<small>服务台</small></span>
      </div>
      <p>校园事务问答智能客服系统 · 教学模拟项目，页面数据与账号均为合成数据</p>
      <button type="button" class="footer-link" @click="emit('login')">登录查看服务台 →</button>
    </footer>
  </div>
</template>

<style scoped>
.home { min-height: 100svh; background: linear-gradient(180deg, #edf3ff 0%, #f6f8fd 46%, #ffffff 100%); color: #1c2b4a; }
.home-nav { position: sticky; top: 0; z-index: 10; display: flex; align-items: center; gap: 28px; padding: 14px clamp(20px, 4vw, 56px); background: #ffffffd9; backdrop-filter: blur(10px); border-bottom: 1px solid #e3ebf7; }
.brand { display: inline-flex; align-items: center; gap: 10px; text-decoration: none; color: #1c2b4a; font-weight: 700; letter-spacing: .02em; }
.mark { display: inline-flex; align-items: flex-end; gap: 3px; width: 26px; height: 25px; color: #3b6ef5; }
.mark i { width: 5px; height: 18px; background: currentColor; border-radius: 2px; }
.mark i:nth-child(2) { height: 24px; }
.mark i:last-child { height: 20px; transform: rotate(-14deg); transform-origin: bottom; }
.brand-text { display: inline-flex; align-items: baseline; gap: 6px; font-size: 1.08rem; }
.brand-text small { font-weight: 500; font-size: .78rem; color: #6b7c99; }
.nav-links { display: flex; gap: 22px; margin-left: 12px; flex: 1; }
.nav-links a { color: #44557a; text-decoration: none; font-size: .9rem; padding: 4px 0; }
.nav-links a:hover { color: #3b6ef5; }
.nav-actions { display: flex; align-items: center; gap: 10px; margin-left: auto; }
.nav-ghost { border: 1px solid #d5e0f2; background: #fff; color: #3c4f76; border-radius: 8px; padding: 7px 14px; font-size: .85rem; }
.nav-ghost:hover { border-color: #9cb8f5; }
.nav-login { border: 0; background: linear-gradient(135deg, #3b6ef5, #5b86f7); color: #fff; border-radius: 8px; padding: 8px 20px; font-size: .88rem; font-weight: 650; box-shadow: 0 8px 18px #3b6ef53d; }
.nav-login:hover { filter: brightness(1.05); }

.hero { position: relative; display: grid; grid-template-columns: minmax(0, 1.06fr) minmax(0, .94fr); gap: clamp(28px, 4vw, 64px); align-items: center; padding: clamp(40px, 6vw, 88px) clamp(20px, 4vw, 56px) clamp(30px, 4vw, 56px); max-width: 1240px; margin: 0 auto; }
.hero-copy, .hero-visual, .topic-tile, .service-card, .flow li { min-width: 0; }
.eyebrow { display: inline-block; font-size: .78rem; letter-spacing: .08em; color: #3b6ef5; background: #e8efff; border: 1px solid #d3e1ff; border-radius: 999px; padding: 4px 12px; margin-bottom: 18px; }
.hero-copy h1 { font: 700 clamp(1.9rem, 3.5vw, 3rem)/1.32 var(--serif); letter-spacing: .01em; color: #16233f; }
.hero-copy h1 span { background: linear-gradient(90deg, #3b6ef5, #7b5cf0); -webkit-background-clip: text; background-clip: text; color: transparent; }
.lead { margin: 16px 0 22px; color: #55658a; font-size: .98rem; line-height: 1.8; max-width: 52ch; }
.topic-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; margin: 0 0 26px; }
.topic-tile { display: flex; align-items: center; gap: 10px; background: #fff; border: 1px solid #e4ecf9; border-radius: 10px; padding: 10px 11px; box-shadow: 0 2px 8px #2b4a7a0d; }
.tile-mark { width: 34px; height: 34px; border-radius: 9px; display: grid; place-items: center; font: 650 15px var(--serif); color: #fff; flex: none; }
.tile-text { display: flex; flex-direction: column; min-width: 0; line-height: 1.35; }
.tile-text b { font-size: .86rem; font-weight: 650; color: #1c2b4a; }
.tile-text small { font-size: .72rem; color: #7c8aa6; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.blue { background: linear-gradient(135deg, #4b7bf5, #6b95fb); }
.violet { background: linear-gradient(135deg, #7b5cf0, #a186f7); }
.green { background: linear-gradient(135deg, #2bb673, #5ccf93); }
.amber { background: linear-gradient(135deg, #f59e0b, #fbbf24); }
.sky { background: linear-gradient(135deg, #0ea5e9, #38bdf8); }
.rose { background: linear-gradient(135deg, #f43f5e, #fb7185); }
.teal { background: linear-gradient(135deg, #0d9488, #2dd4bf); }
.indigo { background: linear-gradient(135deg, #4f46e5, #818cf8); }
.slate { background: linear-gradient(135deg, #475569, #64748b); }

.hero-cta { display: flex; align-items: center; gap: 16px; flex-wrap: wrap; }
.cta-primary { border: 0; background: linear-gradient(135deg, #f97316, #fb923c); color: #fff; border-radius: 10px; padding: 12px 26px; font-size: .98rem; font-weight: 650; box-shadow: 0 10px 22px #f9731638; display: inline-flex; align-items: center; gap: 8px; }
.cta-primary:hover { filter: brightness(1.04); transform: translateY(-1px); }
.cta-link { color: #3b6ef5; text-decoration: none; font-size: .9rem; font-weight: 600; }
.cta-link:hover { text-decoration: underline; }

.hero-visual { position: relative; min-height: 360px; display: grid; place-items: center; }
.visual-glow { position: absolute; inset: 8% 2%; background: radial-gradient(circle at 30% 25%, #cfe0ff 0%, transparent 55%), radial-gradient(circle at 75% 70%, #e3d7ff 0%, transparent 55%); filter: blur(6px); border-radius: 40px; opacity: .9; }
.mock-card { position: relative; width: min(100%, 400px); background: #ffffff; border: 1px solid #e2eaf7; border-radius: 16px; padding: 20px; box-shadow: 0 26px 60px #37558a26; }
.mock-card header { display: flex; align-items: center; gap: 8px; font-size: .78rem; color: #7c8aa6; margin-bottom: 14px; }
.mock-dot { width: 8px; height: 8px; border-radius: 50%; background: #2bb673; box-shadow: 0 0 0 4px #2bb67322; }
.mock-q { align-self: flex-end; width: fit-content; margin-left: auto; background: linear-gradient(135deg, #3b6ef5, #5b86f7); color: #fff; border-radius: 12px 12px 4px 12px; padding: 9px 13px; font-size: .9rem; margin-bottom: 12px; }
.mock-a { background: #f4f7fd; border: 1px solid #e4ecf9; border-radius: 12px 12px 12px 4px; padding: 12px 13px; }
.mock-a p { font-size: .84rem; line-height: 1.75; color: #33446a; }
.mock-cite { margin-top: 10px; padding-top: 8px; border-top: 1px dashed #cfdcf3; font-size: .72rem; color: #7c8aa6; }
.mock-card footer { display: flex; gap: 6px; margin-top: 12px; }
.mock-pill { border: 1px solid #e2eaf7; border-radius: 999px; padding: 3px 10px; font-size: .72rem; color: #6b7c99; }
.mock-pill.good { background: #eaf9f0; border-color: #bfe8d2; color: #1c7c54; }
.float-chip { position: absolute; background: #fff; border: 1px solid #e2eaf7; border-radius: 999px; padding: 6px 13px; font-size: .76rem; color: #3c4f76; box-shadow: 0 10px 24px #37558a1f; white-space: nowrap; }
.chip-one { top: 10%; left: 0; }
.chip-two { bottom: 14%; right: 0; }
.chip-three { bottom: 0; left: 12%; }

.trust { display: flex; flex-wrap: wrap; justify-content: center; align-items: center; gap: 12px 20px; padding: 18px clamp(20px, 4vw, 56px); background: #ffffffb3; border-top: 1px solid #e7eef9; border-bottom: 1px solid #e7eef9; color: #5b6c8e; font-size: .82rem; }
.trust i { width: 4px; height: 4px; border-radius: 50%; background: #b9c9e6; }

.services, .flow { max-width: 1180px; margin: 0 auto; padding: clamp(40px, 5vw, 68px) clamp(20px, 4vw, 56px) 0; }
.section-head { margin-bottom: 24px; }
.section-head .eyebrow { margin-bottom: 10px; }
.section-head h2 { font: 700 clamp(1.45rem, 2.4vw, 2rem)/1.35 var(--serif); color: #16233f; }
.service-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 18px; }
.service-card { background: #fff; border: 1px solid #e4ecf9; border-radius: 16px; padding: 22px; box-shadow: 0 10px 26px #2b4a7a0f; display: flex; flex-direction: column; }
.service-art { height: 96px; border-radius: 12px; display: grid; place-items: center; margin-bottom: 16px; font: 700 2rem var(--serif); color: #fff; }
.service-art span { width: 58px; height: 58px; border-radius: 16px; background: #ffffff2e; display: grid; place-items: center; border: 1px solid #ffffff5c; }
.service-card h3 { font: 650 1.12rem/1.4 var(--serif); color: #16233f; display: flex; align-items: baseline; gap: 8px; }
.service-card h3 small { font: 500 .74rem/1 var(--serif); color: #7c8aa6; border: 1px solid #e2eaf7; border-radius: 999px; padding: 2px 8px; }
.service-card p { margin: 10px 0 12px; color: #55658a; font-size: .88rem; line-height: 1.75; }
.service-card ul { list-style: none; padding: 0; margin: auto 0 0; display: grid; gap: 7px; }
.service-card li { position: relative; padding-left: 16px; color: #3c4f76; font-size: .82rem; line-height: 1.6; }
.service-card li::before { content: ''; position: absolute; left: 0; top: .55em; width: 6px; height: 6px; border-radius: 50%; background: #7ea6f8; }

.flow { padding-bottom: 56px; }
.flow ol { list-style: none; display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 14px; padding: 0; margin: 0; }
.flow li { background: #fff; border: 1px solid #e4ecf9; border-radius: 14px; padding: 18px; display: flex; flex-direction: column; gap: 8px; box-shadow: 0 6px 18px #2b4a7a0d; }
.flow li b { display: flex; align-items: center; gap: 8px; font: 650 1rem var(--serif); color: #16233f; }
.flow li b i { width: 24px; height: 24px; border-radius: 50%; background: #e8efff; color: #3b6ef5; display: grid; place-items: center; font: 650 .78rem var(--serif); font-style: normal; }
.flow li span { color: #55658a; font-size: .84rem; line-height: 1.7; }

.home-footer { display: flex; flex-wrap: wrap; align-items: center; justify-content: center; gap: 10px 24px; padding: 26px clamp(20px, 4vw, 56px); background: #10243f; color: #c7d5ea; font-size: .82rem; }
.home-footer .mark { color: #7fb2ff; }
.home-footer .brand-text { color: #fff; }
.footer-brand small { color: #9db4d4; }
.footer-link { border: 1px solid #ffffff40; background: #ffffff14; color: #ffffff; border-radius: 8px; padding: 7px 14px; font-size: .82rem; }
.footer-link:hover { background: #ffffff24; }

@media (max-width: 1020px) {
  .hero { grid-template-columns: 1fr; }
  .hero-visual { min-height: 320px; margin-top: 8px; }
  .topic-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); }
  .service-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .flow ol { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 760px) {
  .nav-links { display: none; }
  .home-nav { gap: 12px; padding: 12px 16px; }
  .nav-ghost { display: none; }
  .brand-text { font-size: .98rem; }
  .hero { padding-top: 34px; }
  .hero-copy h1 { font-size: 1.6rem; }
  .lead { font-size: .92rem; }
  .topic-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .topic-tile { padding: 8px 9px; gap: 8px; }
  .tile-text small { white-space: normal; }
  .service-grid, .flow ol { grid-template-columns: 1fr; }
  .float-chip { display: none; }
  .hero-visual { min-height: 300px; }
}
@media (prefers-reduced-motion: no-preference) {
  .nav-login, .cta-primary, .service-card, .topic-tile { transition: transform .15s ease, box-shadow .2s ease, filter .15s ease; }
}
</style>
