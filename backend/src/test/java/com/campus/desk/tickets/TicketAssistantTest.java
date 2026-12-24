package com.campus.desk.tickets;

import com.campus.desk.knowledge.KnowledgeVersion;
import com.campus.desk.knowledge.KnowledgeVersionRepository;
import com.campus.desk.knowledge.rag.RagGateway;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class TicketAssistantTest {
    @Test void generatedDraftRequiresValidSourceAndExcludesPrivateNotes() {
        var knowledge = mock(KnowledgeVersionRepository.class);
        var model = mock(DeskModel.class);
        var rag = mock(RagGateway.class);
        var doc = new KnowledgeVersion("v1", "item", "宿舍报修", "后勤", "1.0", "已发布", "请登记报修", "学生", "指南", null, null);
        when(knowledge.findAllPublished()).thenReturn(List.of(doc));
        when(knowledge.findPublishedByIds(List.of("v1"))).thenReturn(Map.of("v1", doc));
        when(rag.enabled()).thenReturn(true);
        when(rag.search(anyString())).thenReturn(List.of(new RagGateway.Hit("gone", 1, "旧版本", "过期信息", 1)));
        var input = new TicketService.Detail(new TicketService.Ticket("a", "宿舍报修", "后勤保障处", "处理中", null, null,
                0, null, null, null, "普通", null, false, null), List.of(), List.of(new TicketService.Note(1,"A","保密",null)));
        var result = new ObjectMapper().createObjectNode().put("summary", "等待维修").put("sourceId", "v1").put("reply", "请登记报修。");
        when(model.generate(anyString(), any())).thenAnswer(call -> {
            assertFalse(call.getArgument(1).toString().contains("保密"));
            return result;
        });
        var assistant = new TicketAssistant(knowledge,rag,model);
        var valid = assistant.suggest(input, "");
        assertEquals("AI 建议", valid.mode());
        assertTrue(valid.reply().contains("《宿舍报修》"));
        assertEquals("AI 润色", assistant.suggest(input, "请登记").mode());
        result.put("sourceId", "gone");
        assertEquals("", assistant.suggest(input, "").reply());
        when(knowledge.findAllPublished()).thenReturn(List.of());
        assertTrue(assistant.suggest(input, "").sources().isEmpty());
    }
}
