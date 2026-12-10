package com.campus.desk.knowledge;

import java.time.Instant;
import java.util.List;

/** C 为学生端提供的只读接口。仅返回指定时刻已发布、有效且学生可见的资料。 */
public interface PublishedGuides {
    record Evidence(String title, String version, String scope, String body) {}
    List<Evidence> forTopic(String topic, Instant at);
}
