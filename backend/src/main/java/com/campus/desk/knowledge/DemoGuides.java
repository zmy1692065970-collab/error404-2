package com.campus.desk.knowledge;

import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class DemoGuides {
    public record Guide(String category, String question, String answer, List<String> variants) {
        public String citation() { return "教学示例 · " + category + "办事指南 · v1.0"; }
    }

    private final List<Guide> guides = List.of(
        new Guide("校园卡", "校园卡丢了怎么办？", "先通过校园卡服务入口办理挂失，防止卡片继续使用。随后查看补卡说明，核对所需证件和领卡方式。", List.of("校园卡丢了", "校园卡怎么挂失", "饭卡丢了怎么办", "校园卡丢失怎么办")),
        new Guide("教务", "怎么申请在读证明？", "进入教务服务入口，找到在读证明申请。核对个人信息，选择证明用途，再按页面提示提交。", List.of("如何开在读证明", "在读证明怎么办理", "在读证明怎么开")),
        new Guide("后勤", "宿舍设施坏了怎么报修？", "在后勤报修入口选择宿舍维修，填写楼栋、房间和故障现象。提交后保留报修编号，用于查询进度。", List.of("宿舍怎么报修", "宿舍灯坏了怎么办", "宿舍维修怎么申请")),
        new Guide("学生事务", "学生证丢了怎么补办？", "先联系所在院系的学生事务窗口登记遗失情况，再核对补办材料、照片要求和领取方式。", List.of("学生证丢了怎么办", "怎么补办学生证", "学生证怎么补办"))
    );

    @org.springframework.lang.Nullable
    public Guide find(String question) {
        String normalized = question.replaceAll("[\\s？?。！!]", "");
        return guides.stream().filter(g -> g.question().replace("？", "").equals(normalized)
                || g.variants().contains(normalized)).findFirst().orElse(null);
    }
}
