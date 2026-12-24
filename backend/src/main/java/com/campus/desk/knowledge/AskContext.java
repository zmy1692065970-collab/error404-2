package com.campus.desk.knowledge;

import com.campus.desk.knowledge.rag.QueryRewriter;

/**
 * 语义回答时附带的提问者背景：来自学生资料与当前对话记忆。
 * 只用于理解提问者身份，不作为回答依据。
 */
public record AskContext(String profileSummary, QueryRewriter.Audience identity, String campus) {
    public static final AskContext EMPTY = new AskContext(null, null, null);
}
