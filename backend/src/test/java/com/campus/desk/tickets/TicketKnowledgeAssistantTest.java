package com.campus.desk.tickets;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TicketKnowledgeAssistantTest {
    private final ObjectMapper json = new ObjectMapper();

    private TicketService.Detail detail(String status, String firstKind, String firstBody, String notes) {
        var student = new TicketService.Message(1, "t1", firstKind, "学生", firstBody, null);
        var agent = new TicketService.Message(2, "t1", "AGENT", "人工客服专员",
            "请在后勤报修入口选择宿舍维修，填写楼栋、房间和故障现象，提交后保留报修编号用于查询进度。", null);
        var ticket = new TicketService.Ticket("3f2a1b0c-0000-0000-0000-000000000000", "宿舍空调坏了怎么报修？",
            "后勤保障处", status, null, null, 2, null, null, null, "普通", null, false, null);
        var list = "STUDENT".equals(firstKind) ? List.of(student, agent) : List.of(agent);
        return new TicketService.Detail(ticket, list,
            List.of(new TicketService.Note(1, "人工客服专员", notes, null)));
    }

    @Test void aiDraftIsValidatedAndNeverSeesPrivateNotes() {
        var model = mock(DeskModel.class);
        var result = json.createObjectNode()
            .put("title", "宿舍设施报修指引")
            .put("category", "后勤")
            .put("applicability", "全体住宿学生")
            .put("body", "宿舍设施损坏时，请在后勤报修入口选择宿舍维修，填写楼栋、房间和故障现象，提交后保留报修编号用于查询进度。");
        when(model.generate(anyString(), any())).thenAnswer(call -> {
            assertFalse(call.getArgument(1).toString().contains("内部备注-保密"));
            return result;
        });
        var draft = new TicketKnowledgeAssistant(model).draft(detail("已回复", "STUDENT", "宿舍空调坏了怎么报修？", "内部备注-保密"));
        assertEquals("AI 整理初稿", draft.mode());
        assertEquals("宿舍设施报修指引", draft.title());
        assertEquals("后勤", draft.category());
        assertEquals("全体住宿学生", draft.applicability());
        assertTrue(draft.body().contains("后勤报修入口"));
        assertTrue(draft.sourceTitle().contains("人工客服咨询单"));
        assertTrue(draft.sourceTitle().startsWith("人工客服咨询单 · 后勤保障处 · #"));
        assertEquals(1, draft.agentReplies().size());
        assertNull(draft.validTo());
        assertEquals(java.time.LocalDate.now(), draft.validFrom());
    }

    @Test void invalidModelDraftFallsBackToOriginalConversationTemplate() {
        var model = mock(DeskModel.class);
        when(model.generate(anyString(), any())).thenReturn(json.createObjectNode()
            .put("title", "宿舍设施报修指引")
            .put("category", "不存在的分类")
            .put("applicability", "全体学生")
            .put("body", "短"));
        var draft = new TicketKnowledgeAssistant(model).draft(detail("已回复", "STUDENT", "宿舍空调坏了怎么报修？", "备注"));
        assertTrue(draft.mode().startsWith("模板整理"));
        assertEquals("宿舍空调坏了怎么报修", draft.title());
        assertEquals("后勤", draft.category());
        assertTrue(draft.body().contains("宿舍空调坏了怎么报修"));
        assertTrue(draft.body().contains("后勤报修入口"));
        assertEquals("全校学生", draft.applicability());
    }

    @Test void requiresAnAgentReplyAndBlocksWithdrawnTickets() {
        var assistant = new TicketKnowledgeAssistant(mock(DeskModel.class));
        var unanswered = new TicketService.Detail(new TicketService.Ticket("t1", "问题", "后勤保障处", "处理中",
                null, null, 1, null, null, null, "普通", null, false, null),
            List.of(new TicketService.Message(1, "t1", "STUDENT", "学生", "问题", null)), List.of());
        var noReply = assertThrows(ResponseStatusException.class, () -> assistant.draft(unanswered));
        assertEquals(409, noReply.getStatusCode().value());
        assertEquals("咨询单还没有人工客服回复，暂不能整理为知识条目", noReply.getReason());

        var withdrawn = assertThrows(ResponseStatusException.class,
            () -> assistant.draft(detail("已撤销", "AGENT", "答复", "")));
        assertEquals(409, withdrawn.getStatusCode().value());
        assertEquals("已撤销的咨询单不能整理进知识库", withdrawn.getReason());
    }
}
