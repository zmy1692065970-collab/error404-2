"""生成回答：只允许用给定片段，输出强制带 [n] 引用并在程序侧校验。"""

from __future__ import annotations

import re
import time

from .config import SETTINGS
from .embedding import RagUnavailable, chat

SYSTEM = (
    "你是校园办事助手。只能依据【资料】回答，禁止使用资料之外的知识。\n"
    "【学生资料】只用于理解提问者身份（如本科生/研究生/留学生、年级、专业），不是回答依据，不能作为事实来源。\n"
    "规则：\n"
    "1. 根据资料完整回答，把资料里与问题相关的要点都写上（例如在哪办理、开放时间、需要带什么、怎么操作）；问地点也要顺带说明办理方式。\n"
    "2. 每句事实后标注来源编号，格式如 [1]、[2]；编号必须是资料里出现过的编号。\n"
    "3. 资料不能直接回答时，只回复：现有资料不足以回答这个问题。不要猜测或编造。\n"
    "4. 中文回答，完整输出，不要把句子、列表或引用截断，不使用 Markdown 标题，不编造电话、网址、金额、时限。\n"
)

JUDGE_SYSTEM = (
    "你是资料审核员。判断【资料】能否直接、完整地回答【问题】。\n"
    "只输出 YES 或 NO，不要输出解释或其他文字。\n"
    "YES 的条件：资料中明确写出回答问题所需的具体内容（条件、步骤、地点、时间、所需材料、金额、期限等），且适用于问题所问的对象。\n"
    "以下情况输出 NO：资料只是主题相近、只出现关键词或只有制度名称；资料没有写出问题要的具体内容；问题问的是个人实时信息（如个人成绩、审批结果、账户情况）而资料只是通用说明；资料与问题对象不符。拿不准时输出 NO。\n"
    "【学生资料】只用于理解提问者身份，不作为回答依据。\n"
)

_CITATION = re.compile(r"\[(\d{1,2})\]")


def _contexts_block(contexts: list[tuple[str, str]]) -> str:
    blocks = []
    for index, (title, text) in enumerate(contexts, start=1):
        label = f"{title}" if title else f"片段{index}"
        blocks.append(f"[{index}] {label}\n{text}")
    return "\n\n".join(blocks)


def _profile_block(profile: str | None) -> str:
    if not profile or not profile.strip():
        return ""
    return f"\n\n【学生资料（仅用于理解提问者，不作为回答依据）】\n{profile.strip()}"


def build_prompt(question: str, contexts: list[tuple[str, str]], profile: str | None = None) -> str:
    return (
        f"{SYSTEM}\n【资料】\n"
        + _contexts_block(contexts)
        + _profile_block(profile)
        + f"\n\n【问题】{question}\n【回答】"
    )


def build_judge_prompt(question: str, contexts: list[tuple[str, str]], profile: str | None = None) -> str:
    return (
        f"{JUDGE_SYSTEM}\n【资料】\n"
        + _contexts_block(contexts)
        + _profile_block(profile)
        + f"\n\n【问题】{question}\n【判定】"
    )


def judge_sufficiency(
    question: str, contexts: list[tuple[str, str]], profile: str | None = None, model: str | None = None
) -> bool:
    """生成前的资料裁判：只有模型明确回答 YES 才允许生成答复。"""
    prompt = build_judge_prompt(question, contexts, profile)
    try:
        message = chat(model, temperature=0.0, num_predict=6).invoke(prompt)
    except Exception as exc:  # noqa: BLE001 - 统一转成不可用
        raise RagUnavailable(f"资料裁判调用失败: {exc}") from exc
    return (message.content or "").strip().upper().startswith("YES")


def parse_citations(answer: str, allowed: int) -> tuple[list[int], int]:
    """返回 (合法引用, 被丢弃的非法引用数)。"""
    found: list[int] = []
    dropped = 0
    for match in _CITATION.finditer(answer):
        number = int(match.group(1))
        if 1 <= number <= allowed:
            if number not in found:
                found.append(number)
        else:
            dropped += 1
    return sorted(found), dropped


def strip_invalid_citations(answer: str, allowed: int) -> str:
    return _CITATION.sub(lambda m: m.group(0) if 1 <= int(m.group(1)) <= allowed else "", answer)


def generate(
    question: str, contexts: list[tuple[str, str]], model: str | None = None, profile: str | None = None
) -> dict:
    started = time.perf_counter()
    prompt = build_prompt(question, contexts, profile)
    message = chat(model).invoke(prompt)
    answer = (message.content or "").strip()
    cited, dropped = parse_citations(answer, len(contexts))
    if dropped:
        answer = strip_invalid_citations(answer, len(contexts))
    return {
        "answer": answer,
        "cited": cited,
        "mode": "rag",
        "model": model or SETTINGS.model,
        "latencyMs": int((time.perf_counter() - started) * 1000),
    }


async def stream_generate(
    question: str, contexts: list[tuple[str, str]], model: str | None = None, profile: str | None = None
):
    """流式生成：先逐段产出 {"type": "token", "text": ...}，最后产出 {"type": "done", ...}。

    模型连接失败时直接抛出 RagUnavailable，由 HTTP 层决定是否降级为模板回答。
    """
    started = time.perf_counter()
    prompt = build_prompt(question, contexts, profile)
    parts: list[str] = []
    async for chunk in chat(model).astream(prompt):
        piece = chunk.content if isinstance(chunk.content, str) else ""
        if piece:
            parts.append(piece)
            yield {"type": "token", "text": piece}
    answer = "".join(parts).strip()
    cited, dropped = parse_citations(answer, len(contexts))
    if dropped:
        answer = strip_invalid_citations(answer, len(contexts))
    yield {
        "type": "done",
        "answer": answer,
        "cited": cited,
        "mode": "rag",
        "model": model or SETTINGS.model,
        "latencyMs": int((time.perf_counter() - started) * 1000),
    }


def template_answer(question: str, contexts: list[tuple[str, str]]) -> dict:
    """模型不可用时的兜底：直接给最相关片段 + 来源编号。"""
    title, text = contexts[0]
    body = text.split("\n", 1)[-1].strip() if "\n" in text else text
    answer = f"关于“{question}”，现有资料显示：{body} [1]"
    return {"answer": answer, "cited": [1], "mode": "template", "model": "none", "latencyMs": 0}
