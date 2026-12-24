"""高校校园事务服务台 · 一键 E2E 冒烟测试（仅使用 Python 标准库）。

前置：后端(18081)、前端(5174) 已启动；RAG(8011) 可选（未启动时自动跳过 RAG 检查）。
用法：python scripts/e2e_smoke.py
环境变量：API_BASE / RAG_BASE / WEB_BASE 可覆盖默认地址；SKIP_RAG=1 跳过 RAG 检查。

覆盖范围：
  1. 服务健康（后端 / 前端 / RAG 可选）
  2. 未登录拦截（401/403）
  3. 学生注册登录、问答（有已发布资料时 ANSWERED，无资料时稳定 NO_EVIDENCE）、历史记录、回答反馈
  4. 流式问答 SSE（token + done 事件）
  5. 知识运营：新建草稿 → 提交 → 自审被拒(403) → 作者撤回（仅一个知识维护演示账号，跨人审核由后端测试覆盖）
  6. 人工咨询闭环：幂等提交 → 受理/回复 → 学生补充/确认 → 重新开启/撤销 → 终态写入拦截
  7. 角色越权与入参校验（400 / 403；授权部门隔离由后端测试用临时限定部门账号覆盖）
退出码：0 全部通过；1 存在失败用例。
"""
import http.cookiejar
import json
import os
import sys
import time
import urllib.error
import urllib.request
import uuid

if hasattr(sys.stdout, 'reconfigure'):
    sys.stdout.reconfigure(encoding='utf-8', errors='replace')

API_BASE = os.environ.get('API_BASE', 'http://127.0.0.1:18081').rstrip('/')
RAG_BASE = os.environ.get('RAG_BASE', 'http://127.0.0.1:8011').rstrip('/')
WEB_BASE = os.environ.get('WEB_BASE', 'http://127.0.0.1:5174').rstrip('/')
SKIP_RAG = os.environ.get('SKIP_RAG') == '1'

results = []


def check(name, condition, detail=''):
    ok = bool(condition)
    results.append((name, ok, detail))
    print(('PASS  ' if ok else 'FAIL  ') + name + ('' if ok else '  -- ' + str(detail)))
    return ok


class Client:
    """每个实例独立保存 Cookie（一个模拟用户）。"""

    def __init__(self):
        self.jar = http.cookiejar.CookieJar()
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.jar))

    def call(self, method, path, body=None, raw=False, timeout=120):
        url = path if path.startswith('http') else API_BASE + path
        data = None
        headers = {}
        if body is not None:
            data = json.dumps(body, ensure_ascii=False).encode('utf-8')
            headers['Content-Type'] = 'application/json'
        req = urllib.request.Request(url, data=data, method=method, headers=headers)
        try:
            with self.opener.open(req, timeout=timeout) as resp:
                text = resp.read().decode('utf-8')
                if raw:
                    return resp.status, text, dict(resp.headers)
                return resp.status, (json.loads(text) if text else None), dict(resp.headers)
        except urllib.error.HTTPError as e:
            text = e.read().decode('utf-8', 'replace')
            try:
                parsed = json.loads(text)
            except Exception:
                parsed = text
            return e.code, parsed, dict(e.headers)

    def get(self, path):
        return self.call('GET', path)

    def post(self, path, body=None):
        return self.call('POST', path, body if body is not None else {})


def parse_sse(text):
    """解析 data: {json} 帧（忽略 event/comment 行）。"""
    events = []
    for line in text.replace('\r\n', '\n').split('\n'):
        line = line.strip()
        if line.startswith('data:'):
            payload = line[5:].strip()
            if payload:
                try:
                    events.append(json.loads(payload))
                except json.JSONDecodeError:
                    events.append({'type': 'raw', 'raw': payload})
    return events


def test_health():
    anon = Client()
    status, body, _ = anon.get(API_BASE + '/api/v1/health')
    check('service.backend_health', status == 200 and isinstance(body, dict) and body.get('database') == 'UP', f'{status} {body}')
    try:
        status, text, _ = anon.call('GET', WEB_BASE + '/', raw=True, timeout=15)
        check('service.frontend_reachable', status == 200 and 'id="app"' in text, f'{status}')
    except Exception as exc:
        check('service.frontend_reachable', False, exc)


def test_rag():
    if SKIP_RAG:
        print('SKIP  service.rag_health (SKIP_RAG=1)')
        return
    anon = Client()
    try:
        status, body, _ = anon.get(RAG_BASE + '/health')
    except Exception as exc:
        print(f'SKIP  service.rag_health (RAG 未启动: {exc})')
        return
    ok = status == 200 and isinstance(body, dict) and 'chunks' in body and 'ollama' in body and 'db' in body
    check('service.rag_health', ok, f'{status} {body}')
    if ok:
        print(f'INFO  RAG 状态: ollama={body.get("ollama")} db={body.get("db")} chunks={body.get("chunks")} model={body.get("model")}')


def test_auth_guard():
    anon = Client()
    status, _, _ = anon.get('/api/v1/questions')
    check('auth.questions_requires_login', status == 401, status)
    status, _, _ = anon.get('/api/v1/admin/knowledge')
    check('auth.knowledge_admin_requires_login', status == 401, status)
    status, _, _ = anon.get('/api/v1/tickets/staff')
    check('auth.ticket_staff_requires_login', status == 401, status)


def register_student(suffix, label):
    c = Client()
    username = f'e2e_{label}_{suffix}'
    status, body, _ = c.post('/api/v1/auth/register', {'username': username, 'password': 'e2epass123'})
    check(f'auth.student_register[{label}]', status == 201 and isinstance(body, dict), f'{status} {body}')
    return c, username


def login_staff(username):
    c = Client()
    status, body, _ = c.post('/api/v1/auth/staff/login', {'username': username, 'password': 'staff123'})
    check(f'auth.staff_login[{username}]', status == 200 and isinstance(body, dict), f'{status} {body}')
    return c


def test_student_chat(suffix):
    student, _ = register_student(suffix, 'chat')
    # 内置示例知识已移除：知识运营台没有已发布资料（或 RAG 未启动）时，规则题应稳定返回 NO_EVIDENCE 而不编造；
    # 只有检索到有效资料时才返回 ANSWERED。
    rule_question = '校园卡丢了怎么办？'
    status, body, _ = student.post('/api/v1/questions', {'text': rule_question})
    ok = (status == 200 and isinstance(body, dict) and body.get('kind') in ('ANSWERED', 'NO_EVIDENCE')
          and body.get('answer'))
    check('chat.rule_question_answered', ok, f'{status} {body}')
    answered = body if ok and body.get('kind') == 'ANSWERED' else {}
    status, hist, _ = student.get('/api/v1/questions')
    check('chat.history_contains_answer', status == 200 and any(q.get('id') == (body or {}).get('id') for q in hist), status)
    if answered.get('id'):
        status, _, _ = student.post(f'/api/v1/questions/{answered["id"]}/feedback', {'value': 'HELPFUL'})
        check('chat.feedback_accepted', status == 204, status)
    else:
        print('SKIP  chat.feedback_accepted (无已命中资料的 ANSWERED 记录)')
    status, detail_body, _ = student.post('/api/v1/questions', {'text': '补校园卡具体收费多少？'})
    check('chat.detail_guard_no_evidence',
          status == 200 and isinstance(detail_body, dict) and detail_body.get('kind') == 'NO_EVIDENCE',
          f'{status} {detail_body}')
    status, _, _ = student.post('/api/v1/questions', {'text': ''})
    check('chat.empty_text_rejected', status == 400, status)

    # 流式问答（SSE）
    status, text, headers = student.call('POST', '/api/v1/questions/stream', {'text': rule_question}, raw=True)
    events = parse_sse(text)
    tokens = [e.get('text', '') for e in events if e.get('type') == 'token']
    done = next((e for e in events if e.get('type') == 'done'), None)
    streamed = ''.join(tokens)
    answer = (done or {}).get('answer') or {}
    check('chat.stream_sse_events',
          status == 200 and 'text/event-stream' in headers.get('Content-Type', '') and tokens and done is not None,
          f'{status} ct={headers.get("Content-Type")} events={[e.get("type") for e in events]}')
    check('chat.stream_answer_matches_tokens',
          done is not None and answer.get('kind') in ('ANSWERED', 'NO_EVIDENCE') and streamed == answer.get('answer'),
          f'streamed={streamed!r} answer={answer.get("answer")!r}')
    status, hist, _ = student.get('/api/v1/questions')
    check('chat.stream_persisted', status == 200 and any(q.get('id') == answer.get('id') for q in hist), status)
    return student


def test_knowledge_flow(suffix):
    editor = login_staff('staff01')
    draft = {
        'title': f'E2E 冒烟条目 {suffix}',
        'category': '其他',
        'body': '这是一条端到端冒烟测试自动创建的知识条目正文，仅用于验证审核发布闭环。',
        'applicability': '全体学生',
        'sourceTitle': 'E2E 自动测试',
        'validFrom': '2026-01-01',
        'validTo': '2027-12-31',
    }
    status, created, _ = editor.post('/api/v1/admin/knowledge', draft)
    vid = created.get('versionId') if isinstance(created, dict) else None
    check('knowledge.create_draft', status == 201 and vid and created.get('status') == '草稿', f'{status} {created}')

    status, submitted, _ = editor.post(f'/api/v1/admin/knowledge/{vid}/submit')
    check('knowledge.submit', status == 200 and submitted.get('status') == '待审核', f'{status} {submitted}')

    status, _, _ = editor.post(f'/api/v1/admin/knowledge/{vid}/approve')
    check('knowledge.self_review_forbidden', status == 403, status)

    status, withdrawn, _ = editor.post(f'/api/v1/admin/knowledge/{vid}/withdraw')
    check('knowledge.owner_withdraws_pending', status == 200 and withdrawn.get('status') == '草稿', f'{status} {withdrawn}')


def test_ticket_flow(suffix):
    student, _ = register_student(suffix, 'ticket')
    request_id = str(uuid.uuid4())
    submission = {'text': 'E2E 自动测试：宿舍楼下路灯坏了三天，请安排检修。', 'department': '后勤保障处',
                  'consent': True, 'requestId': request_id}
    status, ticket, _ = student.post('/api/v1/tickets', submission)
    tid = ticket.get('id') if isinstance(ticket, dict) else None
    check('ticket.create', status == 201 and tid and ticket.get('status') == '待受理', f'{status} {ticket}')

    status, replay, _ = student.post('/api/v1/tickets', submission)
    check('ticket.create_idempotent_replay', status == 201 and isinstance(replay, dict) and replay.get('id') == tid,
          f'{status} {replay}')
    status, _, _ = student.post('/api/v1/tickets', {**submission, 'text': '同一个请求标识但内容不同'})
    check('ticket.create_request_conflict', status == 409, status)

    agent = login_staff('agent01')
    status, staff_list, _ = agent.get('/api/v1/tickets/staff')
    check('ticket.agent_sees_department_tickets', status == 200 and any(t.get('id') == tid for t in staff_list), status)
    staff = login_staff('staff01')
    status, _, _ = staff.get(f'/api/v1/tickets/{tid}')
    check('ticket.non_agent_forbidden', status == 403, status)

    status, accepted, _ = agent.post(f'/api/v1/tickets/{tid}/accept')
    check('ticket.agent_accept', status == 200 and accepted.get('ticket', {}).get('status') == '处理中', f'{status} {accepted}')

    status, detail, _ = agent.post(f'/api/v1/tickets/{tid}/messages', {'body': '已收到报修，今天下午安排维修师傅处理。'})
    check('ticket.agent_reply', status == 200 and len(detail.get('messages', [])) == 1 and detail['ticket']['status'] == '已回复', f'{status} {detail}')

    status, detail, _ = student.get(f'/api/v1/tickets/{tid}')
    check('ticket.student_reads_reply', status == 200 and len(detail.get('messages', [])) == 1, f'{status} {detail}')

    status, detail, _ = student.post(f'/api/v1/tickets/{tid}/messages', {'body': '谢谢，麻烦尽快。'})
    check('ticket.student_follow_up', status == 200 and len(detail.get('messages', [])) == 2
          and detail.get('ticket', {}).get('status') == '处理中', f'{status} {detail}')

    status, _, _ = student.post(f'/api/v1/tickets/{tid}/close')
    check('ticket.close_waits_for_agent_reply', status == 409, status)

    status, detail, _ = agent.post(f'/api/v1/tickets/{tid}/messages', {'body': '维修师傅已到场，路灯已恢复。'})
    check('ticket.agent_answers_follow_up', status == 200 and len(detail.get('messages', [])) == 3
          and detail.get('ticket', {}).get('status') == '已回复', f'{status} {detail}')
    status, closed, _ = student.post(f'/api/v1/tickets/{tid}/close')
    check('ticket.student_close', status == 200 and closed.get('ticket', {}).get('status') == '已关闭', f'{status} {closed}')
    status, again, _ = student.post(f'/api/v1/tickets/{tid}/close')
    check('ticket.student_close_idempotent', status == 200 and again.get('ticket', {}).get('status') == '已关闭',
          f'{status} {again}')
    status, _, _ = student.post(f'/api/v1/tickets/{tid}/withdraw')
    check('ticket.closed_cannot_be_withdrawn', status == 409, status)
    status, reopened, _ = student.post(f'/api/v1/tickets/{tid}/reopen')
    check('ticket.student_reopen', status == 200 and reopened.get('ticket', {}).get('status') == '待受理', f'{status} {reopened}')

    second_id = str(uuid.uuid4())
    status, second, _ = student.post('/api/v1/tickets', {'text': 'E2E 自动测试：将撤销的咨询单。', 'department': '教务处',
                                                         'consent': True, 'requestId': second_id})
    sid = second.get('id') if isinstance(second, dict) else None
    status, withdrawn, _ = student.post(f'/api/v1/tickets/{sid}/withdraw')
    check('ticket.student_withdraw', status == 200 and withdrawn.get('ticket', {}).get('status') == '已撤销',
          f'{status} {withdrawn}')
    status, again, _ = student.post(f'/api/v1/tickets/{sid}/withdraw')
    check('ticket.student_withdraw_idempotent', status == 200 and again.get('ticket', {}).get('status') == '已撤销',
          f'{status} {again}')
    status, _, _ = student.post(f'/api/v1/tickets/{sid}/messages', {'body': '撤销后还能补充吗？'})
    check('ticket.withdrawn_rejects_student_message', status == 409, status)
    status, _, _ = agent.post(f'/api/v1/tickets/{sid}/accept')
    check('ticket.withdrawn_rejects_accept', status == 409, status)

    status, _, _ = student.post('/api/v1/tickets', {'text': '缺少同意', 'department': '后勤保障处', 'consent': False})
    check('ticket.consent_required', status == 400, status)
    status, _, _ = student.get('/api/v1/tickets/staff')
    check('ticket.student_cannot_access_staff_list', status == 403, status)


def main():
    suffix = time.strftime('%m%d%H%M%S')
    test_health()
    test_rag()
    test_auth_guard()
    student = test_student_chat(suffix)
    test_knowledge_flow(suffix)
    test_ticket_flow(suffix)

    failed = [r for r in results if not r[1]]
    print()
    print(f'==== E2E 结果：{len(results) - len(failed)}/{len(results)} 通过 ====')
    if failed:
        for name, _, detail in failed:
            print(f'  FAILED: {name} -> {detail}')
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
