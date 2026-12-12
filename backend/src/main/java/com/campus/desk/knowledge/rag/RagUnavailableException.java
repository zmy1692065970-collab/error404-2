package com.campus.desk.knowledge.rag;

/** RAG 侧车不可用（未启动、超时、5xx）。调用方必须降级，不得让异常冒到学生端。 */
public class RagUnavailableException extends RuntimeException {
    public RagUnavailableException(String message) {
        super(message);
    }

    public RagUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
