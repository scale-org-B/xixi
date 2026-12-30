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
import java.util.Map;

@Component
@Slf4j
public class TextToImageTool implements ToolInterface {

    private final DoubaoService doubaoService;
    private final HttpClient httpClient = HttpClient.newHttpClient();

    @Value("${tools.default-provider:doubao}")
    private String defaultProvider;

    @Value("${tools.text-to-image.api-url:}")
    private String customApiUrl;

    @Value("${tools.text-to-image.api-key:}")
    private String customApiKey;

    public TextToImageTool(DoubaoService doubaoService) {
        this.doubaoService = doubaoService;
    }

    @Override
    public String getName() {
        return "textToImage";
    }

    @Override
    public String getDescription() {
        return "文生图工具：根据文字描述生成漫画风格图片";
    }

    @Override
    public Object execute(Map<String, Object> parameters) {
        String prompt = (String) parameters.get("prompt");
        String style = parameters.get("style") != null ? (String) parameters.get("style") : null;
        String resolution = parameters.get("resolution") != null ? (String) parameters.get("resolution") : "1024x1024";
        String provider = parameters.get("provider") != null ? (String) parameters.get("provider") : defaultProvider;
        
        log.info("调用文生图工具: prompt={}, style={}, resolution={}, provider={}", prompt, style, resolution, provider);
        
        try {
            String imageUrl;
            if ("doubao".equals(provider)) {
                imageUrl = doubaoService.textToImage(prompt, style, resolution, "");
            } else {
                imageUrl = callCustomApi(prompt, style, resolution);
            }
            log.info("文生图完成，结果: {}", imageUrl);
            return imageUrl;
        } catch (Exception e) {
            log.error("文生图失败: {}", e.getMessage());
            throw new RuntimeException("文生图失败: " + e.getMessage(), e);
        }
    }

    private String callCustomApi(String prompt, String style, String resolution) throws Exception {
        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("prompt", prompt);
        requestBody.put("style", style);
        requestBody.put("resolution", resolution);
        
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
        return (String) result.getOrDefault("image_url", "");
    }
}