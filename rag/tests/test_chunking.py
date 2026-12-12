"""切片与引用解析的纯函数测试（不需要 Ollama / PG）。"""

from rag.answer import parse_citations, strip_invalid_citations
from rag.chunking import decorate, split_body


def test_split_paragraphs():
    body = "第一段讲校园卡挂失。\n\n第二段讲补卡材料。\n\n第三段讲领卡方式。"
    chunks = split_body(body, max_chars=500)
    assert len(chunks) == 3
    assert chunks[0].startswith("第一段")


def test_long_paragraph_splits_and_overlaps():
    sentences = "".join(f"这是第{i}句说明。" for i in range(1, 60))
    chunks = split_body(sentences, max_chars=100, overlap=10)
    assert len(chunks) > 3
    assert all(len(c) <= 110 for c in chunks)
    # 相邻片段保留重叠尾巴
    assert chunks[1][:5] in chunks[0]


def test_empty_body():
    assert split_body("   ") == []


def test_decorate():
    assert decorate("正文", "校园卡", "挂失") == "【校园卡｜挂失】\n正文"
    assert decorate("正文", "", "") == "正文"


def test_parse_citations_keeps_valid_and_counts_dropped():
    cited, dropped = parse_citations("先挂失 [1]，再补卡 [2]，另有 [7] 不可信。", allowed=2)
    assert cited == [1, 2]
    assert dropped == 1


def test_strip_invalid_citations():
    assert strip_invalid_citations("依据 [1] 与 [9]", 3) == "依据 [1] 与 "
