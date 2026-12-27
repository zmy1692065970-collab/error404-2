package com.campus.desk.chat;

import com.campus.desk.knowledge.AskContext;
import com.campus.desk.knowledge.PublishedGuides;
import com.campus.desk.knowledge.PublishedGuides.Evidence;
import com.campus.desk.knowledge.SemanticFallback;
import com.campus.desk.knowledge.rag.QueryRewriter;
import com.campus.desk.platform.StudentProfile;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
class ChatResolver {
    record Result(String kind, String answer, Evidence evidence, String contextQuestion, List<String> choices) {
        Result(String kind, String answer, Evidence evidence, String contextQuestion) {
            this(kind, answer, evidence, contextQuestion, List.of());
        }

        Result {
            choices = choices == null ? List.of() : List.copyOf(choices);
        }
    }

    /** 回答一次提问所需的上下文：上一段问题（用于追问拼接）、学生资料、当前对话记忆。 */
    record AskState(String previousQuestion, StudentProfile profile, ConversationMemory memory) {}

    private final PublishedGuides guides;
    private final SemanticFallback fallback;

    ChatResolver(PublishedGuides guides, SemanticFallback fallback) {
        this.guides = guides;
        this.fallback = fallback;
    }

    Result resolve(String text, String previousQuestion, Instant now) {
        return resolveWithState(text, new AskState(previousQuestion, null, ConversationMemory.EMPTY), now, null);
    }

    /** 流式版本：answer 文本逐段回调 onToken（确定性口径一次回调整段，语义兜底随模型逐段回调）。 */
    Result resolve(String text, String previousQuestion, Instant now, Consumer<String> onToken) {
        return resolveWithState(text, new AskState(previousQuestion, null, ConversationMemory.EMPTY), now, onToken);
    }

    Result resolveWithState(String text, AskState state, Instant now, Consumer<String> onToken) {
        Consumer<String> tokens = onToken == null ? token -> {} : onToken;
        AskState ask = state == null ? new AskState(null, null, ConversationMemory.EMPTY) : state;
        StudentProfile profile = ask.profile() == null ? StudentProfile.empty("") : ask.profile();
        ConversationMemory memory = ask.memory() == null ? ConversationMemory.EMPTY : ask.memory();
        String previousQuestion = ask.previousQuestion();
        String raw = text == null ? "" : text;
        String q = normalize(text);
        if (q.matches(".*(查|查询|查看|看看|告诉我|帮我).*(我的|本人)?(余额|成绩|审批结果|资格结果).*")) {
            return send(message("OUT_OF_SCOPE", "我只能提供办事指引，无法查询个人账户或审批结果。需要协助时，可以转人工咨询。"), tokens);
        }
        // 关于提问者本人的问题：只用学生资料与当前对话记忆直接回答，不交给模型生成
        if (PersonalAssistant.isPersonalQuestion(raw)) {
            return send(message("ANSWERED", PersonalAssistant.answer(raw, profile, memory)), tokens);
        }
        String campus = null;
        if (q.equals("东校区") || q.equals("西校区")) {
            if (previousQuestion == null) return send(noEvidence(), tokens);
            campus = q;
            q = normalize(previousQuestion).replace("东校区", "").replace("西校区", "");
        } else if (q.contains("东校区") != q.contains("西校区")) {
            campus = q.contains("东校区") ? "东校区" : "西校区";
            q = q.replace(campus, "");
        }
        // 身份澄清按钮的回复（如"我是本科生"）：把上一轮的原问题接回来再检索
        String question = text;
        boolean identityReply = campus == null && previousQuestion != null && !previousQuestion.isBlank()
                && normalize(question).length() <= 12 && QueryRewriter.identityOf(question) != null;
        if (identityReply) {
            question = previousQuestion + " " + question;
            q = normalize(question);
        } else if (campus == null && previousQuestion != null && !previousQuestion.isBlank()) {
            // 卡片内追问：把原问题接在追问前再检索，避免"需要什么材料"这类追问失去上下文
            String nq = normalize(question);
            boolean acknowledgement = nq.isEmpty()
                    || nq.matches("^(谢谢|好的|好|嗯|哦|可以|行|知道了|明白了|收到|在吗)$");
            if (!acknowledgement) {
                question = previousQuestion + " " + question;
            }
        }
        String topic = topic(q);
        if (topic == null) {
            AskContext context = new AskContext(profileSummary(profile, memory, campus),
                    effectiveIdentity(raw, memory, profile), campus);
            return withFallback(question, tokens, context);
        }
        boolean needsCampus = topic.equals("CARD_DESK");
        if (needsCampus && campus == null && previousQuestion != null && !previousQuestion.isBlank()
                && memory.campus() != null) {
            // 本次对话里说过校区：后续追问不再重复询问
            campus = memory.campus();
        }
        String rawCampus = normalize(raw);
        String context = needsCampus ? (previousQuestion != null && (rawCampus.equals("东校区") || rawCampus.equals("西校区")) ? previousQuestion : raw) : null;
        List<Evidence> available;
        try {
            available = guides.forTopic(topic, now);
        } catch (RuntimeException unavailable) {
            return send(message("UNAVAILABLE", "知识服务暂时无法读取资料。请稍后重试，或转人工咨询。"), tokens);
        }
        if (available.isEmpty()) {
            AskContext askContext = new AskContext(profileSummary(profile, memory, campus),
                    effectiveIdentity(raw, memory, profile), campus);
            return withFallback(question, tokens, askContext);
        }
        if (needsCampus && campus == null) {
            return send(new Result("CLARIFY", "两个演示校区的补办地点不同。请选择你需要咨询的校区。", null, context), tokens);
        }
        String scope = campus;
        var matching = available.stream().filter(e -> e.scope().equals("各校区学生") || e.scope().equals(scope)).distinct().toList();
        if (matching.isEmpty()) return send(noEvidence(), tokens);
        if (matching.size() > 1) return send(message("CONFLICT", "当前有多条适用资料，无法确认应采用哪一条。请转人工核实。"), tokens);
        Evidence evidence = matching.get(0);
        return send(new Result("ANSWERED", evidence.body(), evidence, context), tokens);
    }

    private static String normalize(String text) {
        return text.replaceAll("[\\p{P}\\s]", "").replaceFirst("^(你好|您好)?(请问|想问一下|我想问一下)?", "")
                .replaceFirst("^(我的|我)", "").replaceFirst("(谢谢|呢|呀|啊)$", "");
    }

    // 整句匹配避免仅凭“校园卡”等词对收费、时限或个人结果作答。
    private static String topic(String q) {
        String card = "(校园卡|饭卡|一卡通)";
        String action = "(?:该?要?(?:怎么办|怎么做|怎么弄|怎么处理|怎么挂失|如何处理|如何挂失))?";
        if (q.matches(card + "(丢了|遗失了?|丢失了?|不见了|掉了)(?:以后|之后)?(?:我)?" + action + "|" + card + "(怎么|如何)挂失|(如何|怎么)挂失" + card)) return "CARD_LOSS";
        if (q.matches(card + "(去|要去)?(哪儿|哪里|哪个窗口)(补办|补卡)|" + card + "(补办|补卡)(地点|在哪里)|在哪里补办" + card)) return "CARD_DESK";
        if (q.matches("(怎么|如何)(申请|开具|开|办理)在读证明|在读证明(如何|怎么)(开具|开|申请|办理)")) return "ENROLLMENT";
        if (q.matches("宿舍(设施坏了|维修)?(怎么|如何)(报修|申请)|宿舍(的)?(灯|水龙头|门锁|空调)坏了(怎么办|怎么报修)?")) return "REPAIR";
        if (q.matches("学生证(丢了|遗失了?|不见了)?(怎么办|怎么补办|如何补办)|(怎么|如何)补办学生证")) return "STUDENT_ID";
        return null;
    }

    /** 确定性规则没命中（或确有主题但无已发布资料）时，尝试本地模型的语义兜底。 */
    private Result withFallback(String text, Consumer<String> tokens, AskContext context) {
        // 收费、时限、电话、个人结果这类细节必须来自权威渠道，示例知识库不含这些事实，
        // 交给模型容易编造，因此语义兜底只接"怎么办/怎么办理"一类的流程问题。
        if (asksForDetails(normalize(text))) return send(noEvidence(), tokens);
        SemanticFallback.Outcome outcome = fallback.answer(text, tokens, context);
        return switch (outcome.kind()) {
            case ANSWERED -> new Result("ANSWERED", outcome.evidence().body(), outcome.evidence(), null);
            case CLARIFY -> new Result("CLARIFY", outcome.message(), null, text, outcome.choices());
            case RELATED -> new Result("RELATED", outcome.message(), null, null);
            case NONE -> send(noEvidence(), tokens);
        };
    }

    private static QueryRewriter.Audience effectiveIdentity(String text, ConversationMemory memory, StudentProfile profile) {
        QueryRewriter.Audience explicit = QueryRewriter.identityOf(text);
        if (explicit != null) return explicit;
        if (memory.identity() != null) return memory.identity();
        if (profile.education() != null && !profile.education().isBlank()) {
            return QueryRewriter.identityOf(profile.education());
        }
        return null;
    }

    /** 学生资料 + 当前对话记忆的合并摘要，交给模型仅用于理解提问者身份。 */
    private static String profileSummary(StudentProfile profile, ConversationMemory memory, String campus) {
        Map<String, String> facts = new LinkedHashMap<>();
        put(facts, "姓名", first(memory.name(), profile.name()));
        put(facts, "学号", profile.studentNo());
        put(facts, "性别", profile.gender());
        put(facts, "年级", first(memory.grade(), profile.grade()));
        put(facts, "专业", first(memory.major(), profile.major()));
        put(facts, "学院", first(memory.college(), profile.college()));
        put(facts, "学历层次", memory.identity() != null ? memory.identity().label() : profile.education());
        put(facts, "校区", campus != null ? campus : memory.campus());
        if (facts.isEmpty()) return null;
        String summary = facts.entrySet().stream().map(e -> e.getKey() + "：" + e.getValue())
                .collect(Collectors.joining("；"));
        return summary.length() <= 500 ? summary : summary.substring(0, 500);
    }

    private static void put(Map<String, String> facts, String key, String value) {
        if (value != null && !value.isBlank()) facts.put(key, value.strip());
    }

    private static String first(String primary, String fallback) {
        return primary != null && !primary.isBlank() ? primary : fallback;
    }

    private static Result send(Result result, Consumer<String> tokens) {
        if (result.answer() != null && !result.answer().isEmpty()) {
            tokens.accept(result.answer());
        }
        return result;
    }

    private static boolean asksForDetails(String q) {
        return q.matches(".*(收费|费用|多少钱|价格|多久|几天|时限|截止|几点|电话|余额|成绩|审批结果|资格结果|进度|结果).*");
    }

    private static Result message(String kind, String text) { return new Result(kind, text, null, null); }
    private static Result noEvidence() { return message("NO_EVIDENCE", "现有资料无法支持这个问题的答复。你可以补充具体事项，或提交人工咨询。"); }
}
