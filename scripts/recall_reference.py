#!/usr/bin/env python3
"""参考文档召回率测试（对 RAG 侧车 /search 接口）。

用法：python -X utf8 scripts/recall_reference.py [--base http://127.0.0.1:8011]

指标说明：
- Hit@1 / Recall@3 / Recall@5 / Recall@8：不设分数阈值（minScore=0）时，排序前 k 条里是否出现任一期望文档；
- Recall@8(≥0.55)：生产检索阈值 0.55 下，返回的 8 条中是否出现期望文档；
- MRR@8：第一条命中的倒数排名均值；
- 未收录问题：语料中没有对应制度文档的提问，统计生产阈值下被误召回（score≥0.55）的条数。

需要先启动 RAG 侧车并完成 docs/reference 入库。
"""

import argparse
import json
import sys
import urllib.request
from pathlib import Path

QUERIES = [
    {"q": "学生转专业需要满足什么条件", "gold": [["转专业", "工作实施细则"]], "note": "转专业"},
    {"q": "专业分流是怎么进行的", "gold": [["分流", "实施办法"], ["分流", "补充通知"]], "note": "专业分流"},
    {"q": "本科生请假审批流程是什么", "gold": [["本科学生请假与考勤管理规定"]], "note": "本科请假"},
    {"q": "教职工请假怎么规定", "gold": [["教职工考勤及请假管理规定"], ["教职工请假制度及假期工资待遇规定"]], "note": "教职工请假"},
    {"q": "本科学生考勤有什么要求", "gold": [["本科学生考勤细则"]], "note": "本科考勤"},
    {"q": "本专科学生奖学金怎么评定", "gold": [["本、专科学生奖学金评定办法"]], "note": "本专科奖学金"},
    {"q": "绣山清寒奖学金申请条件", "gold": [["绣山清寒奖学金"]], "note": "绣山清寒奖学金"},
    {"q": "研究生国家助学金怎么发放", "gold": [["研究生国家助学金"]], "note": "研究生国家助学金"},
    {"q": "校园一卡通资金怎么结算", "gold": [["校园一卡通资金结算"]], "note": "一卡通资金结算"},
    {"q": "校园一卡通怎么管理", "gold": [["校园一卡通管理办法"]], "note": "一卡通管理办法"},
    {"q": "辅修专业有什么规定", "gold": [["辅修管理"]], "note": "辅修"},
    {"q": "学生违纪处分有哪些种类", "gold": [["关于印发学生违纪处分办法"]], "note": "学生违纪处分"},
    {"q": "本科生毕业设计论文怎么写", "gold": [["本科毕业设计", "工作管理办法"]], "note": "毕业论文"},
    {"q": "推荐免试攻读硕士研究生怎么申请", "gold": [["推荐接收免试攻读"]], "note": "推免"},
    {"q": "国家级大学生创新创业训练计划项目怎么申报", "gold": [["国家级大学生创新创业训练计划"]], "note": "大创项目"},
    {"q": "大学生创新创业活动学分怎么认定", "gold": [["创新创业活动学分认定"]], "note": "创新创业学分"},
    {"q": "科研经费（科技类）怎么管理", "gold": [["科研经费", "科技类", "管理办法"]], "note": "科研经费科技类"},
    {"q": "横向科研经费怎么使用", "gold": [["横向科研经费"]], "note": "横向科研经费"},
    {"q": "校园车辆通行怎么管理", "gold": [["车辆管理办法"]], "note": "车辆管理"},
    {"q": "实验室安全怎么管理", "gold": [["实验室安全管理办法"]], "note": "实验室安全"},
    {"q": "实验室危险废弃物如何处理", "gold": [["实验室危险废弃物"]], "note": "实验室危废"},
    {"q": "研究生学费怎么收", "gold": [["研究生学费管理办法"]], "note": "研究生学费"},
    {"q": "学分制收费管理规定", "gold": [["学分制收费"]], "note": "学分制收费"},
    {"q": "本科生出国（境）学习交流有什么资助", "gold": [["本科生出国", "学习交流资助"]], "note": "出国交流资助"},
    {"q": "与国内高校交换培养本科生", "gold": [["交换培养本科生"]], "note": "国内交换"},
    {"q": "学生申诉怎么提出", "gold": [["学生申诉处理委员会"]], "note": "学生申诉"},
    {"q": "研究生学籍管理办法", "gold": [["研究生学籍管理办法"]], "note": "研究生学籍"},
    {"q": "学科竞赛获奖怎么奖励", "gold": [["学科竞赛管理规定"], ["江兴浩学生学科竞赛奖励基金"], ["互联网+", "挑战杯"]], "note": "学科竞赛"},
    {"q": "研究生学位论文抽检", "gold": [["学位论文抽检"]], "note": "论文抽检"},
    {"q": "教职工行政纪律处分", "gold": [["教职工行政纪律处分"]], "note": "教职工纪律处分"},
    {"q": "本科学生学业困难怎么办", "gold": [["学业困难管理"]], "note": "学业困难"},
    {"q": "退役复学学生奖学金", "gold": [["退役复学学生专项奖学金"]], "note": "退役复学奖学金"},
    {"q": "硕士研究生招生考试自命题怎么管理", "gold": [["硕士研究生招生考试自命题"]], "note": "自命题管理"},
    {"q": "国际学生违纪处分", "gold": [["国际学生违纪处分办法"]], "note": "国际学生违纪"},
    {"q": "研究生三助岗位助学金", "gold": [["三助"]], "note": "研究生三助"},
]

NEGATIVE_QUERIES = [
    {"q": "校园卡丢了去哪里补办", "note": "校园卡补办"},
    {"q": "图书馆开放时间是几点", "note": "图书馆"},
    {"q": "宿舍空调坏了怎么报修", "note": "宿舍维修"},
    {"q": "在读证明怎么申请", "note": "在读证明"},
    {"q": "缓考怎么申请", "note": "缓考"},
    {"q": "快递驿站几点关门", "note": "快递"},
    {"q": "食堂饭卡充值在哪里", "note": "食堂"},
]


def norm(text: str) -> str:
    return (
        text.replace(" ", "")
        .replace("（", "(")
        .replace("）", ")")
        .replace("《", "")
        .replace("》", "")
        .replace("“", "")
        .replace("”", "")
        .replace("'", "")
    )


def post_json(base: str, path: str, payload: dict) -> dict:
    req = urllib.request.Request(
        base.rstrip("/") + path,
        data=json.dumps(payload, ensure_ascii=False).encode("utf-8"),
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=60) as resp:
        return json.loads(resp.read().decode("utf-8"))


def is_gold(title: str, gold: list[list[str]]) -> bool:
    t = norm(title)
    return any(all(norm(part) in t for part in alt) for alt in gold)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", default="http://127.0.0.1:8011")
    parser.add_argument("--top-k", type=int, default=10)
    parser.add_argument("--threshold", type=float, default=0.55)
    parser.add_argument("--json", default="")
    parser.add_argument("--py", default="")
    args = parser.parse_args()

    hits_at_1 = hits_at_3 = hits_at_5 = hits_at_8 = 0
    threshold_hits = 0
    mrr_sum = 0.0
    top1_scores: list[float] = []
    rows: list[dict] = []
    misses: list[dict] = []

    for item in QUERIES:
        res = post_json(
            args.base, "/search", {"query": item["q"], "topK": max(args.top_k, 10), "minScore": 0.0}
        )
        hits = res.get("hits", [])[: args.top_k]
        rank = 0
        for i, h in enumerate(hits, start=1):
            if is_gold(h.get("title", ""), item["gold"]):
                rank = i
                break
        top1 = hits[0] if hits else None
        top1_score = float(top1.get("score", 0.0)) if top1 else 0.0
        top1_scores.append(top1_score)
        if rank == 1:
            hits_at_1 += 1
        if 0 < rank <= 3:
            hits_at_3 += 1
        if 0 < rank <= 5:
            hits_at_5 += 1
        if 0 < rank <= 8:
            hits_at_8 += 1
            mrr_sum += 1.0 / rank
        thresh_rank = 0
        for i, h in enumerate(hits, start=1):
            if float(h.get("score", 0.0)) >= args.threshold and i <= 8 and is_gold(h.get("title", ""), item["gold"]):
                thresh_rank = i
                break
        if thresh_rank:
            threshold_hits += 1
        row = {
            "query": item["q"],
            "note": item["note"],
            "rank": rank,
            "top1_score": round(top1_score, 4),
            "top1_title": top1.get("title", "") if top1 else "",
            "threshold_hit": bool(thresh_rank),
            "above_threshold_count": sum(1 for h in hits if float(h.get("score", 0.0)) >= args.threshold),
        }
        rows.append(row)
        if rank == 0:
            misses.append(row)

    n = len(QUERIES)
    neg_rows = []
    for item in NEGATIVE_QUERIES:
        res = post_json(
            args.base, "/search", {"query": item["q"], "topK": 8, "minScore": 0.0}
        )
        hits = res.get("hits", [])[:8]
        above = [h for h in hits if float(h.get("score", 0.0)) >= args.threshold]
        neg_rows.append(
            {
                "query": item["q"],
                "note": item["note"],
                "max_score": round(float(hits[0].get("score", 0.0)) if hits else 0.0, 4),
                "above_threshold_count": len(above),
                "top1_title": hits[0].get("title", "") if hits else "",
            }
        )

    print("=" * 96)
    print(f"参考文档召回率测试  base={args.base}  topK={args.top_k}  threshold={args.threshold}  语料问题={n}")
    print("=" * 96)
    print(f"{'#':>3}  {'首次命中':<8} {'Top1分':<7} {'阈值内':<6} 问题 / Top1 文档")
    for i, r in enumerate(rows, start=1):
        rank_text = f"第{r['rank']}名" if r["rank"] else "未命中"
        print(f"{i:>3}  {rank_text:<8} {r['top1_score']:<7.3f} {str(r['above_threshold_count']):<6} {r['query']}")
        print(f"       期望[{r['note']}]  Top1: {r['top1_title']}")
    print("-" * 96)
    print(
        f"Positive({n})  Hit@1={hits_at_1}/{n} ({hits_at_1/n:.1%})  "
        f"Recall@3={hits_at_3}/{n} ({hits_at_3/n:.1%})  "
        f"Recall@5={hits_at_5}/{n} ({hits_at_5/n:.1%})  "
        f"Recall@8={hits_at_8}/{n} ({hits_at_8/n:.1%})"
    )
    print(
        f"MRR@8={mrr_sum/n:.3f}  Recall@8(≥{args.threshold})={threshold_hits}/{n} ({threshold_hits/n:.1%})  "
        f"Top1平均分={sum(top1_scores)/n:.3f}  未命中数={len(misses)}"
    )
    print("-" * 96)
    print("未收录问题（语料无对应制度，检查生产阈值下的误召回）：")
    for r in neg_rows:
        print(f"  {r['query']}（{r['note']}）最高分={r['max_score']:.3f} ≥阈值条数={r['above_threshold_count']} Top1={r['top1_title']}")
    print("-" * 96)
    if misses:
        print("未命中问题清单：")
        for r in misses:
            print(f"  - {r['query']}（{r['note']}）Top1={r['top1_title']}（{r['top1_score']:.3f}）")

    if args.json:
        Path(args.json).write_text(
            json.dumps(
                {
                    "base": args.base,
                    "threshold": args.threshold,
                    "positive": rows,
                    "negative": neg_rows,
                    "summary": {
                        "positive_total": n,
                        "hit_at_1": hits_at_1,
                        "recall_at_3": hits_at_3,
                        "recall_at_5": hits_at_5,
                        "recall_at_8": hits_at_8,
                        "mrr_at_8": round(mrr_sum / n, 4),
                        "recall_at_8_threshold": threshold_hits,
                        "top1_avg_score": round(sum(top1_scores) / n, 4),
                    },
                },
                ensure_ascii=False,
                indent=2,
            ),
            encoding="utf-8",
        )
        print(f"JSON 已写入 {args.json}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
