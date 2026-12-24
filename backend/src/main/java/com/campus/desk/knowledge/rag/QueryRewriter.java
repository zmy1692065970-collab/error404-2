package com.campus.desk.knowledge.rag;

import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 语义兜底前的轻量查询理解：去掉"不是外国人"这类否定表述（向量检索对否定词不敏感，
 * "不是外国人"反而会把检索推向留学生资料），并识别提问者身份与资料适用对象。
 */
public final class QueryRewriter {
    private static final Pattern NEGATED_IDENTITY = Pattern.compile(
            "(?:我|本人)?(?:不是|并非|不属于|非)(?:外国人|外国留学生|留学生|国际学生|来华留学生|研究生|硕士生|硕士|博士生|博士|本科生|专科生|大专生|专升本)(?:学生|的同学|的学生)?");
    private static final List<Audience> ORDER = List.of(Audience.UNDERGRAD, Audience.GRADUATE, Audience.INTERNATIONAL);

    public enum Audience {
        UNDERGRAD("本科生", "我是本科生"),
        GRADUATE("研究生", "我是研究生"),
        INTERNATIONAL("留学生", "我是留学生"),
        GENERAL("通用", null);

        private final String label;
        private final String choice;

        Audience(String label, String choice) {
            this.label = label;
            this.choice = choice;
        }

        public String label() { return label; }
        public String choice() { return choice; }
    }

    private QueryRewriter() {}

    /** 送给向量检索与模型的查询：去掉否定身份短语，身份明确时补上规范词（如"我是本科生"）。 */
    public static String rewrite(String question) {
        String original = question == null ? "" : question.strip();
        String cleaned = NEGATED_IDENTITY.matcher(original).replaceAll("")
                .replaceAll("[，,、；;]{2,}", "，").replaceAll("^[，,、；;\\s]+", "").strip();
        Audience identity = identityOf(cleaned);
        if (identity != null && !cleaned.contains(identity.label())) {
            cleaned = cleaned.isBlank() ? identity.choice() : cleaned + " " + identity.choice();
        }
        return cleaned.isBlank() ? original : cleaned;
    }

    /** 提问中声明的身份；否定短语先剔除；同时提到多个身份或未提身份返回 null。 */
    public static Audience identityOf(String question) {
        if (question == null) return null;
        String s = NEGATED_IDENTITY.matcher(question).replaceAll("").replaceAll("[\\p{P}\\s]", "");
        boolean international = s.matches(".*(留学生|外国人|国际学生|来华).*");
        boolean graduate = s.matches(".*(研究生|硕士|博士|研一|研二|研三).*");
        boolean undergrad = s.matches(".*(本科生|本科|专科生|专科|大专|专升本|大一|大二|大三|大四).*");
        int matches = (international ? 1 : 0) + (graduate ? 1 : 0) + (undergrad ? 1 : 0);
        if (matches != 1) return null;
        if (international) return Audience.INTERNATIONAL;
        return graduate ? Audience.GRADUATE : Audience.UNDERGRAD;
    }

    /** 从知识库条目标题判断资料面向的对象；判断不出时为通用。 */
    public static Audience audienceOfTitle(String title) {
        if (title == null || title.isBlank()) return Audience.GENERAL;
        if (title.matches(".*(留学生|来华|国际学生|外国人|留学奖学金生).*")) return Audience.INTERNATIONAL;
        if (title.matches(".*(研究生|硕士|博士).*")) return Audience.GRADUATE;
        if (title.matches(".*(本科生|本科|专科|专升本).*")) return Audience.UNDERGRAD;
        return Audience.GENERAL;
    }

    /** 澄清按钮的展示顺序固定为 本科生 → 研究生 → 留学生，只保留实际命中的类别。 */
    public static List<Audience> ordered(Collection<Audience> audiences) {
        return ORDER.stream().filter(audiences::contains).toList();
    }
}
