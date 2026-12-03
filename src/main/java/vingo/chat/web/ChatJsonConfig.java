package vingo.chat.web;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.annotation.JsonDeserialize;
import vingo.api.model.ChatMessageRequest;

/** Thứ tự SVG là nền sân trước, sau đó từng sơ đồ ghế và loại tương ứng. */
@Configuration(proxyBeanMethods = false)
public class ChatJsonConfig {
    @Bean
    JsonMapperBuilderCustomizer chatUploadOrderCustomizer() {
        return builder -> builder.addMixIn(ChatMessageRequest.class, OrderedUploads.class);
    }

    private abstract static class OrderedUploads {
        @JsonDeserialize(as = LinkedHashSet.class)
        public abstract void setUploadIds(Set<UUID> ids);
    }
}
