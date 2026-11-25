package com.example.dify.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;

/**
 * POST /v1/chat-messages 请求体（聊天接口）。
 *
 * <p>字段与 Dify 官方 API 一一对应，{@code null} 字段不会发送。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ChatMessageRequest(
        @JsonProperty("inputs") Map<String, Object> inputs,
        String query,
        String user,
        @JsonProperty("response_mode") ResponseMode responseMode,
        @JsonProperty("conversation_id") String conversationId,
        @JsonProperty("auto_generate_name") Boolean autoGenerateName,
        List<ChatFile> files) {

    /**
     * 附件引用。先调 POST /v1/files/upload 上传，拿返回的 id 填 {@code uploadFileId}。
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ChatFile(
            String type,
            @JsonProperty("transfer_method") String transferMethod,
            @JsonProperty("upload_file_id") String uploadFileId,
            String url) {
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private Map<String, Object> inputs = Map.of();
        private String query;
        private String user;
        private ResponseMode responseMode = ResponseMode.BLOCKING;
        private String conversationId;
        private Boolean autoGenerateName;
        private List<ChatFile> files;

        public Builder inputs(Map<String, Object> inputs) {
            this.inputs = inputs;
            return this;
        }

        public Builder query(String query) {
            this.query = query;
            return this;
        }

        public Builder user(String user) {
            this.user = user;
            return this;
        }

        public Builder responseMode(ResponseMode responseMode) {
            this.responseMode = responseMode;
            return this;
        }

        /** 传 null 或空串 = 开启新会话；传已有会话 id = 继续该会话（带上下文） */
        public Builder conversationId(String conversationId) {
            this.conversationId = conversationId;
            return this;
        }

        public Builder autoGenerateName(Boolean autoGenerateName) {
            this.autoGenerateName = autoGenerateName;
            return this;
        }

        public Builder files(List<ChatFile> files) {
            this.files = files;
            return this;
        }

        public ChatMessageRequest build() {
            return new ChatMessageRequest(inputs, query, user, responseMode, conversationId, autoGenerateName, files);
        }
    }
}
