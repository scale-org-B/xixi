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
public class ImageToImageTool implements ToolInterface {

    private final DoubaoService doubaoService;
    private final HttpClient httpClient = HttpClient.newHttpClient();

    @Value("${tools.default-provider:doubao}")
    private String defaultProvider;

    @Value("${tools.image-to-image.api-url:}")
    private String customApiUrl;

    @Value("${tools.image-to-image.api-key:}")
    private String customApiKey;

    public ImageToImageTool(DoubaoService doubaoService) {
        this.doubaoService = doubaoService;
    }

    @Override
    public String getName() {
        return "imageToImage";
    }

    @Override
    public String getDescription() {
        return "图生图工具：基于原图进行风格转换或修改";
    }

    @Override
    public Object execute(Map<String, Object> parameters) {
        String imageUrl = (String) parameters.get("imageUrl");
        String prompt = (String) parameters.get("prompt");
        Float strength = parameters.get("strength") != null ? ((Number) parameters.get("strength")).floatValue() : 0.7f;
        String provider = parameters.get("provider") != null ? (String) parameters.get("provider") : defaultProvider;
        
        log.info("调用图生图工具: imageUrl={}, prompt={}, strength={}, provider={}", imageUrl, prompt, strength, provider);
        
        try {
            String resultUrl;
            if ("doubao".equals(provider)) {
                resultUrl = doubaoService.imageToImage(imageUrl, prompt, strength);
            } else {
                resultUrl = callCustomImageApi(imageUrl, prompt, strength);
            }
            log.info("图生图完成，结果: {}", resultUrl);
            return resultUrl;
        } catch (Exception e) {
            log.error("图生图失败: {}", e.getMessage());
            throw new RuntimeException("图生图失败: " + e.getMessage(), e);
        }
    }

    private String callCustomImageApi(String imageUrl, String prompt, Float strength) throws Exception {
        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("image_url", imageUrl);
        requestBody.put("prompt", prompt);
        requestBody.put("strength", strength);
        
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