package com.campus.desk.chat;

import com.campus.desk.knowledge.rag.QueryRewriter;
import com.campus.desk.knowledge.rag.QueryRewriter.Audience;
import com.campus.desk.platform.StudentProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 回答"我是谁/我的学号是什么"这类关于提问者本人的问题。
 * 只用学生资料与当前对话记忆直接作答，不调用模型，避免编造个人信息。
 */
final class PersonalAssistant {
    private static final String FIELD = "(姓名|名字|学号|性别|年级|专业|学院|学历层次|学历|身份|校区)";
    private static final String SUFFIX = "(?:是多少|是什么|是啥|叫什么|叫啥|是哪个|是哪|多少|呢|吗|了|呀)?";
    private static final Pattern MY_FIELD = Pattern.compile("^我的?" + FIELD + SUFFIX + "$");
    private static final Pattern REMEMBER_FIELD = Pattern.compile(
            "^(?:你还?|还?)(?:记得|知道)我(?:的)?" + FIELD + SUFFIX + "$");
    private static final Pattern WHAT_FIELD = Pattern.compile(
            "^(?:你还?|还?)?(?:记得|知道)?我(?:读|学|是|上|念)(?:的)?(?:是)?什么(专业|学院|年级|学历|身份|校区)的?吗?$");
    private static final Pattern SHORT_QUESTION = Pattern.compile(
            "^(?:我(?:大几|几年级|哪一级|哪个学院|哪个专业|什么专业|什么学历|什么身份)|你知道我(?:读|学|是|上|念)什么(?:专业|学院|年级|学历|身份)吗?).*$");
    private static final Pattern GENERAL = Pattern.compile(
            "^(?:我是谁|我叫什么(?:名字)?|我叫啥|知道我(?:是谁|叫什么)|记得我(?:是谁|叫什么)|你还?记得我(?:是谁)?(?:吗)?|你还?记得我叫什么(?:名字)?(?:吗)?|你知道我(?:是谁|叫什么)吗?|你知道我叫什么名字吗?|还?认得我吗)$");
    private static final Pattern MEMBERSHIP = Pattern.compile("^我是(本科生|研究生|留学生|专科生)吗$");
    private static final Pattern CAMPUS_WHERE = Pattern.compile(
            "^(?:你还?|还?)(?:记得|知道)?我(?:现在)?(?:在|是|去的?|属于)?(?:哪个|哪一个|什么)校区(?:呢|啊|呀|吗)?$");

    private PersonalAssistant() {}

    static boolean isPersonalQuestion(String text) {
        String compact = compact(text);
        if (compact.isEmpty()) return false;
        return GENERAL.matcher(compact).matches() || MY_FIELD.matcher(compact).matches()
                || REMEMBER_FIELD.matcher(compact).matches() || WHAT_FIELD.matcher(compact).matches()
                || SHORT_QUESTION.matcher(compact).matches() || MEMBERSHIP.matcher(compact).matches()
                || CAMPUS_WHERE.matcher(compact).matches();
    }

    static String answer(String text, StudentProfile profile, ConversationMemory memory) {
        StudentProfile p = profile == null ? StudentProfile.empty("") : profile;
        ConversationMemory m = memory == null ? ConversationMemory.EMPTY : memory;
        String compact = compact(text);
        String name = first(m.name(), p.name());
        String grade = first(m.grade(), p.grade());
        String major = first(m.major(), p.major());
        String college = first(m.college(), p.college());
        String identity = m.identity() != null ? m.identity().label() : blankToNull(p.education());
        String campus = blankToNull(m.campus());

        Matcher membership = MEMBERSHIP.matcher(compact);
        if (membership.matches()) {
            String asked = membership.group(1);
            if (identity == null) {
                return "我还不确定你是不是" + asked + "。你可以在首页的“个人资料”里填写学历层次，或直接告诉我。";
            }
            return asked.equals(identity) ? "是的，你是" + asked + "。" : "不是，根据你的资料，你是" + identity + "。";
        }

        if (compact.contains("学号")) return field("学号", p.studentNo(), "学号", true);
        if (compact.contains("性别")) return field("性别", blankToNull(p.gender()), "性别", true);
        if (compact.contains("年级") || compact.contains("大几") || compact.contains("几年级") || compact.contains("哪一级")) {
            return grade == null ? "我还不了解你的年级。你可以在首页的“个人资料”里填写年级，或直接告诉我“我是大二本科生”。"
                    : "你的年级是" + grade + "。";
        }
        if (compact.contains("专业")) return field("专业", major, "专业", true);
        if (compact.contains("学院")) return field("学院", college, "学院", true);
        if (compact.contains("学历") || compact.contains("层次") || compact.contains("身份")) {
            return identity == null ? "我还不确定你的身份（本科生/研究生/留学生）。你可以在首页的“个人资料”里填写学历层次，或直接告诉我。"
                    : "你的学历层次是" + identity + "。";
        }
        if (compact.contains("校区")) {
            return campus == null ? "我还不确定你咨询的校区，你可以说“东校区”或“西校区”。"
                    : "你当前对话里提到的校区是" + campus + "。";
        }
        if (compact.contains("名字") || compact.contains("我叫")) {
            return name == null ? "我还不了解你的姓名。你可以在首页的“个人资料”里填写姓名，我会直接读取到。"
                    : "你叫" + name + "。";
        }

        List<String> facts = new ArrayList<>();
        add(facts, "姓名", name);
        add(facts, "学号", blankToNull(p.studentNo()));
        add(facts, "性别", blankToNull(p.gender()));
        add(facts, "身份", identity);
        add(facts, "年级", grade);
        add(facts, "专业", major);
        add(facts, "学院", college);
        add(facts, "校区", campus);
        if (facts.isEmpty()) {
            return "我还不了解你的信息。你可以在首页的“个人资料”里填写姓名、学号、年级和专业，我就能直接读到了。";
        }
        return "根据你的个人资料和本次对话，我记得：" + String.join("，", facts) + "。";
    }

    private static String field(String label, String value, String key, boolean fromProfile) {
        if (value != null) return "你的" + label + "是" + value + "。";
        return "你的资料里还没有填写" + key + "，可以在首页的“个人资料”里补充。";
    }

    private static void add(List<String> facts, String label, String value) {
        if (value != null) facts.add(label + value);
    }

    private static String first(String primary, String fallback) {
        String chosen = blankToNull(primary);
        return chosen != null ? chosen : blankToNull(fallback);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static String compact(String text) {
        return text == null ? "" : text.replaceAll("[\\p{P}\\s]", "");
    }
}
