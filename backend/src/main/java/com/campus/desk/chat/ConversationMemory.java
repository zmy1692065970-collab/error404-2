package com.campus.desk.chat;

import com.campus.desk.knowledge.rag.QueryRewriter;
import com.campus.desk.knowledge.rag.QueryRewriter.Audience;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 仅属于当前这一次对话的短期记忆：从学生在本对话里说过的话中提取。
 * 随会话保存，不写入学生资料，也不会带到新的对话中。
 */
record ConversationMemory(String name, Audience identity, String campus, String grade, String major, String college) {
    static final ConversationMemory EMPTY = new ConversationMemory(null, null, null, null, null, null);

    private static final Pattern NAME = Pattern.compile(
            "(?:我叫|我的名字(?:是|叫)?|我名字(?:是|叫)?)\\s*([\\u4e00-\\u9fa5A-Za-z·]{2,12}?)(?=[，,。.！!？?\\s]|$)");
    private static final Pattern GRADE = Pattern.compile("(大[一二三四]|研[一二三]|\\d{4}级)");
    private static final Pattern MAJOR_DECLARED = Pattern.compile(
            "我的?(?:所学)?专业(?:是|为|叫|叫做)?[：:\\s]*([\\u4e00-\\u9fa5A-Za-z0-9]{2,20}?)(?:专业)?(?=[，,。.！!？?\\s]|$)");
    private static final Pattern MAJOR_SPOKEN = Pattern.compile(
            "我(?:学的是|读的是|学的|读的|学(?!习)|读)(?:是|专业是|的专业是)?[：:\\s]*([\\u4e00-\\u9fa5A-Za-z0-9]{2,20}?)(?:专业)?(?=[，,。.！!？?\\s]|$)");
    private static final Pattern COLLEGE = Pattern.compile(
            "我的?(?:所在)?学院(?:是|为|叫)?[：:\\s]*([\\u4e00-\\u9fa5]{2,20}?)(?=[，,。.！!？?\\s]|$)");

    ConversationMemory {
        name = clean(name);
        if (identity == Audience.GENERAL) identity = null;
        campus = clean(campus);
        grade = clean(grade);
        major = clean(major);
        college = clean(college);
    }

    /** 从学生本轮说的话里提取能记住的事实，覆盖式合并到当前记忆。 */
    ConversationMemory withText(String text) {
        if (text == null || text.isBlank()) return this;
        String nextName = name;
        String nextCampus = campus;
        String nextGrade = grade;
        String nextMajor = major;
        String nextCollege = college;
        Audience nextIdentity = identity;
        Matcher nameMatcher = NAME.matcher(text);
        if (nameMatcher.find()) nextName = nameMatcher.group(1);
        Matcher gradeMatcher = GRADE.matcher(text);
        if (gradeMatcher.find()) nextGrade = gradeMatcher.group(1);
        Matcher majorMatcher = MAJOR_DECLARED.matcher(text);
        if (!majorMatcher.find()) majorMatcher = MAJOR_SPOKEN.matcher(text);
        if (majorMatcher.find()) nextMajor = majorMatcher.group(1);
        Matcher collegeMatcher = COLLEGE.matcher(text);
        if (collegeMatcher.find()) nextCollege = collegeMatcher.group(1);
        boolean east = text.contains("东校区");
        boolean west = text.contains("西校区");
        if (east != west) nextCampus = east ? "东校区" : "西校区";
        Audience detected = QueryRewriter.identityOf(text);
        if (detected != null) nextIdentity = detected;
        return new ConversationMemory(nextName, nextIdentity, nextCampus, nextGrade, nextMajor, nextCollege);
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
