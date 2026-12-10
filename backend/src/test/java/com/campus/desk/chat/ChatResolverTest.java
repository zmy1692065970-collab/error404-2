package com.campus.desk.chat;

import com.campus.desk.knowledge.PublishedGuides.Evidence;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ChatResolverTest {
    private final Instant now = Instant.parse("2026-12-10T12:00:00Z");

    @Test void conflictingSourcesDoNotProduceAnAnswer() {
        var resolver = new ChatResolver((topic, at) -> List.of(
                new Evidence("示例一", "1", "各校区学生", "说明甲"), new Evidence("示例二", "2", "各校区学生", "说明乙")));
        var result = resolver.resolve("宿舍怎么报修", null, now);
        assertEquals("CONFLICT", result.kind());
        assertNull(result.evidence());
    }

    @Test void anUnavailableProviderCanHandOffWithoutInventingEvidence() {
        var resolver = new ChatResolver((topic, at) -> { throw new IllegalStateException("unavailable"); });
        var result = resolver.resolve("学生证怎么补办", null, now);
        assertEquals("UNAVAILABLE", result.kind());
        assertNull(result.evidence());
    }

    @Test void inapplicableCampusIsNotCited() {
        var resolver = new ChatResolver((topic, at) -> List.of(new Evidence("测试", "1", "东校区", "说明")));
        assertEquals("NO_EVIDENCE", resolver.resolve("西校区", "校园卡去哪里补办？", now).kind());
    }
}
