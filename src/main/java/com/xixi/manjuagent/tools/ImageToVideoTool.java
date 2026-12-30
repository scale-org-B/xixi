package com.xixi.manjuagent.tools;

import com.xixi.manjuagent.agent.ToolCallAgent.ToolInterface;
import com.xixi.manjuagent.service.DoubaoService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
@Slf4j
public class ImageToVideoTool implements ToolInterface {

    private final DoubaoService doubaoService;
    private final HttpClient httpClient = HttpClient.newHttpClient();

    @Value("${tools.default-provider:doubao}")
    private String defaultProvider;

    @Value("${tools.text-to-image.api-url:}")
    private String customApiUrl;

    @Value("${tools.text-to-image.api-key:}")
    private String customApiKey;

    public ImageToVideoTool(DoubaoService doubaoService) {
        this.doubaoService = doubaoService;
    }

    @Override
    public String getName() {
        return "imageToVideo";
    }

    @Override
    public String getDescription() {
        return "图生视频工具：将图片转换为视频";
    }

    @Override
    @SuppressWarnings("unchecked")
    public Object execute(Map<String, Object> parameters) {
        List<String> imageUrls = (List<String>) parameters.get("imageUrls");
        Integer duration = parameters.get("duration") != null ? ((Number) parameters.get("duration")).intValue() : 10;
        String provider = parameters.get("provider") != null ? (String) parameters.get("provider") : defaultProvider;
        
        log.info("调用图生视频工具: imageUrls数量={}, duration={}, provider={}", imageUrls != null ? imageUrls.size() : 0, duration, provider);
        
        try {
            String videoUrl;
            if ("doubao".equals(provider)) {
                if (imageUrls != null && !imageUrls.isEmpty()) {
                    // 使用图生视频API，传递图片URL
                    videoUrl = doubaoService.imageToVideo(imageUrls, duration, "1080p");
                } else {
                    // 文生视频
                    String prompt = parameters.get("prompt") != null 
                            ? (String) parameters.get("prompt") 
                            : "生成一个动画视频";
                    videoUrl = doubaoService.textToVideo(prompt, duration, "1080p");
                }
            } else {
                videoUrl = callCustomVideoApi(imageUrls, duration, parameters);
            }
            log.info("图生视频完成，结果: {}", videoUrl);
            return videoUrl;
        } catch (Exception e) {
            log.error("图生视频失败: {}", e.getMessage());
            throw new RuntimeException("图生视频失败: " + e.getMessage(), e);
        }
    }

    private String callCustomVideoApi(List<String> imageUrls, Integer duration, Map<String, Object> parameters) throws Exception {
        Map<String, Object> requestBody = new HashMap<>();
        if (imageUrls != null && !imageUrls.isEmpty()) {
            requestBody.put("image_urls", imageUrls);
        }
        if (parameters.get("prompt") != null) {
            requestBody.put("prompt", parameters.get("prompt"));
        }
        requestBody.put("duration", duration);
        
        String jsonBody = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(requestBody);
        
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(customApiUrl))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + customApiKey)
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        
        if (response.statusCode() != 200) {
            throw new RuntimeException("API请求失败: " + response.statusCode());
        }
        
        Map<String, Object> result = new com.fasterxml.jackson.databind.ObjectMapper().readValue(response.body(), Map.class);
        return (String) result.getOrDefault("video_url", "");
    }
}