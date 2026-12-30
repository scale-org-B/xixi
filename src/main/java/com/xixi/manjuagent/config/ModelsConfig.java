package com.xixi.manjuagent.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "models")
public class ModelsConfig {
    
    private JimengConfig jimeng;
    private QwenConfig qwen;
    private DeepseekConfig deepseek;
    
    @Data
    public static class JimengConfig {
        private String apiUrl;
        private String apiKey;
        private String videoApiKey;
        private String videoModelId;
        private boolean enabled;
    }
    
    @Data
    public static class QwenConfig {
        private String apiUrl;
        private String apiKey;
        private boolean enabled;
    }
    
    @Data
    public static class DeepseekConfig {
        private String apiUrl;
        private String apiKey;
        private boolean enabled;
    }
}
