#!/usr/bin/env python3
"""恢复演示数据（可重复执行）：回答知识库恢复后的“演示问答记录”和人工咨询工单。

使用真实接口，不直接写库：
  1. 演示学生 studemo1 / pass1234 提问恢复后的演示知识条目（教学示例与 K-05~K-11），
     并生成一条卡片内多轮对话（怎么申请奖学金 -> 我是本科生 -> 国家奖学金…）；
  2. 演示学生提交 3 张不同部门的咨询单，由 agent01 / staff123 受理回复，
     其中一张由学生确认解决并评价，形成 待受理 / 已回复 / 已关闭 三种状态。

运行前提：后端 18081 与 RAG 侧车 8011 已启动；先重启过后端（执行 DemoKnowledgeSeeder），
并等待后端日志出现“RAG 启动入库完成”（首次启动约需 30~60 秒，未完成时新条目检索不到）。
用法：python scripts/seed_demo_records.py
环境变量：CAMPUS_BASE_URL 可覆盖后端地址。
"""
import http.cookiejar
import json
import os
import urllib.error
import urllib.request
import uuid

BASE = os.environ.get('CAMPUS_BASE_URL', 'http://127.0.0.1:18081').rstrip('/')


class Client:
    def __init__(self):
        self.jar = http.cookiejar.CookieJar()
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.jar))

    def call(self, method, path, body=None, timeout=180):
        data = None if body is None else json.dumps(body, ensure_ascii=False).encode('utf-8')
        headers = {'Content-Type': 'application/json'} if data is not None else {}
        request = urllib.request.Request(BASE + path, data=data, method=method, headers=headers)
        try:
            with self.opener.open(request, timeout=timeout) as response:
                raw = response.read().decode('utf-8')
                return response.status, (json.loads(raw) if raw else None)
        except urllib.error.HTTPError as error:
            raw = error.read().decode('utf-8', 'replace')
            try:
                return error.code, json.loads(raw)
            except ValueError:
                return error.code, {'message': raw}


def login(path, username, password, label):
    client = Client()
    status, body = client.call('POST', path, {'username': username, 'password': password})
    if status != 200:
        raise SystemExit(f'{label} 登录失败：{status} {body}')
    return client


DEMO_QUESTIONS = [
    ('校园卡丢了怎么办？', '教学示例 · 校园卡挂失指南'),
    ('怎么申请在读证明？', '教学示例 · 在读证明申请指引'),
    ('宿舍设施坏了怎么报修？', '教学示例 · 宿舍报修说明'),
    ('学生证丢了怎么办？', '教学示例 · 学生证补办指南'),
    ('图书馆打印在哪里？', '图书馆自助打印复印'),
    ('快递驿站怎么取件？', '快递驿站取件指引'),
    ('校园网密码怎么重置？', '校园网密码重置指引'),
    ('校园邮箱怎么开通？', '校园邮箱开通指引'),
]

CONVERSATION = [
    ('怎么申请奖学金', None, '我是本科生'),
    ('我是本科生', None, '国家奖学金需要网上申报吗？'),
    ('国家奖学金需要网上申报吗？', None, None),
]


def ask(client, text, reply_to=None):
    body = {'text': text}
    if reply_to is not None:
        body['replyTo'] = reply_to
    status, result = client.call('POST', '/api/v1/questions', body)
    if status != 200 or not isinstance(result, dict):
        print(f'  提问失败 {status}: {text} -> {result}')
        return None
    source = (result.get('evidence') or {}).get('title') or '（无来源）'
    print(f"  [{result.get('kind')}] {text} -> {source}")
    return result


def seed_questions(student):
    status, history = student.call('GET', '/api/v1/questions')
    if status != 200:
        raise SystemExit(f'读取问答记录失败：{status} {history}')
    roots = {item.get('text'): item for item in history or []}

    for text, expected in DEMO_QUESTIONS:
        if text in roots:
            print(f'  已存在，跳过：{text}')
            continue
        answer = ask(student, text)
        if answer:
            source = (answer.get('evidence') or {}).get('title') or ''
            mark = 'OK' if expected in source else f'注意：期望来源包含「{expected}」'
            print(f'    {mark}')

    if '怎么申请奖学金' in roots:
        print('  已存在，跳过卡片内对话：怎么申请奖学金')
        return
    root = ask(student, '怎么申请奖学金')
    if not root:
        return
    # CLARIFY 时追问“我是本科生”，再追问国家奖学金申报方式，三轮留在同一张卡片内
    follow = ask(student, '我是本科生', root.get('id'))
    if not follow:
        return
    if (follow.get('kind') == 'CLARIFY'):
        print('    提示：身份补充后仍要求澄清，请检查 DemoTeachingGuides/检索结果。')
    ask(student, '国家奖学金需要网上申报吗？', follow.get('id'))


def find_ticket(student, text, department):
    status, tickets = student.call('GET', '/api/v1/tickets')
    if status != 200:
        raise SystemExit(f'读取咨询单失败：{status} {tickets}')
    for ticket in tickets or []:
        if ticket.get('text') == text and ticket.get('department') == department:
            return ticket
    return None


def ticket_status(client, ticket_id):
    status, detail = client.call('GET', f'/api/v1/tickets/{ticket_id}')
    if status != 200 or not isinstance(detail, dict):
        return None
    return (detail.get('ticket') or {}).get('status')


def seed_tickets(student, agent):
    tickets = [
        {
            'text': '宿舍卫生间水龙头一直漏水，已经报修三天了，麻烦尽快安排师傅上门。',
            'department': '后勤保障处',
            'accept': True,
            'reply': '已联系维修师傅，今天下午 3 点前上门检修，请保持手机畅通。',
            'close': True,
        },
        {
            'text': '校园卡补办之后，原来卡里的余额什么时候能到新卡？',
            'department': '校园卡服务中心',
            'accept': True,
            'reply': '补卡后原卡余额会在 24 小时内自动转入新卡，如未到账请携带新卡到校园卡服务中心窗口核对。',
            'close': False,
        },
        {
            'text': '在读证明上的专业名称和教务系统不一致，怎么更正？',
            'department': '教务处',
            'accept': False,
        },
    ]
    for spec in tickets:
        text, department = spec['text'], spec['department']
        ticket = find_ticket(student, text, department)
        if ticket is None:
            status, ticket = student.call('POST', '/api/v1/tickets', {
                'text': text,
                'department': department,
                'consent': True,
                'requestId': str(uuid.uuid5(uuid.NAMESPACE_URL, 'campus-desk-demo:' + text)),
            })
            if status != 201 or not isinstance(ticket, dict):
                print(f'  创建咨询单失败 {status}: {text} -> {ticket}')
                continue
        ticket_id = ticket['id']
        state = ticket_status(agent, ticket_id)
        if spec.get('accept') and state == '待受理':
            agent.call('POST', f'/api/v1/tickets/{ticket_id}/accept')
            state = ticket_status(agent, ticket_id)
        if spec.get('reply') and state in ('处理中', '已回复') and not _has_agent_reply(agent, ticket_id, spec['reply']):
            agent.call('POST', f'/api/v1/tickets/{ticket_id}/messages', {'body': spec['reply']})
            state = ticket_status(agent, ticket_id)
        if spec.get('close') and state == '已回复':
            student.call('POST', f'/api/v1/tickets/{ticket_id}/close')
            state = ticket_status(student, ticket_id)
            if state == '已关闭':
                student.call('POST', f'/api/v1/tickets/{ticket_id}/rating', {'stars': 5})
        print(f'  {department}: {state} —— {text}')


def _has_agent_reply(agent, ticket_id, body):
    status, detail = agent.call('GET', f'/api/v1/tickets/{ticket_id}')
    if status != 200 or not isinstance(detail, dict):
        return False
    return any(message.get('body') == body for message in detail.get('messages') or [])


def main():
    status, _ = Client().call('GET', '/api/v1/health')
    if status != 200:
        raise SystemExit(f'后端未就绪：{BASE}/api/v1/health -> {status}')
    student = login('/api/v1/auth/login', 'studemo1', 'pass1234', '演示学生')
    agent = login('/api/v1/auth/staff/login', 'agent01', 'staff123', '演示客服')
    print('== 演示问答记录 ==')
    seed_questions(student)
    print('== 演示咨询工单 ==')
    seed_tickets(student, agent)
    print('完成。可用 student studemo1 / pass1234 查看「问答记录」「人工咨询」。')


if __name__ == '__main__':
    main()
