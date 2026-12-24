package com.campus.desk.knowledge;

import java.time.Instant;
import java.util.List;

/** C 为学生端提供的只读接口。仅返回指定时刻已发布、有效且学生可见的资料。 */
public interface PublishedGuides {
    /** sourceId 指向可打开查看的已发布知识版本；旧数据或测试构造时可缺省。 */
    record Evidence(String title, String version, String scope, String body, String sourceId) {
        public Evidence(String title, String version, String scope, String body) {
            this(title, version, scope, body, null);
        }
    }
    List<Evidence> forTopic(String topic, Instant at);
}
