package com.xixi.manjuagent.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

@Service
@Slf4j
public class DoubaoService {

    @Value("${doubao.api-key}")
    private String apiKey;

    @Value("${doubao.api-secret}")
    private String apiSecret;

    @Value("${doubao.text-to-image-url}")
    private String textToImageUrl;

    @Value("${doubao.image-to-image-url}")
    private String imageToImageUrl;

    @Value("${doubao.text-to-video-url}")
    private String textToVideoUrl;

    @Value("${doubao.image-to-video-url}")
    private String imageToVideoUrl;

    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final ObjectMapper objectMapper = new ObjectMapper();

    public String textToImage(String prompt, String style, String resolution, String negativePrompt) throws IOException, InterruptedException {
        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("prompt", prompt);
        if (style != null && !style.isEmpty()) {
            requestBody.put("style", style);
        }
        requestBody.put("resolution", resolution != null ? resolution : "1024x1024");
        
        if (negativePrompt != null && !negativePrompt.isEmpty()) {
            requestBody.put("negative_prompt", negativePrompt);
        }

        String jsonBody = objectMapper.writeValueAsString(requestBody);
        String response = sendRequest(textToImageUrl, jsonBody);
        
        Map<String, Object> result = objectMapper.readValue(response, Map.class);
        if (result.containsKey("data") && result.get("data") instanceof Map) {
            Map<String, Object> data = (Map<String, Object>) result.get("data");
            return (String) data.get("image_url");
        }
        
        throw new RuntimeException("文生图失败: " + response);
    }

    public String imageToImage(String imageUrl, String prompt, Float strength) throws IOException, InterruptedException {
        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("image_url", imageUrl);
        requestBody.put("prompt", prompt);
        requestBody.put("strength", strength != null ? strength : 0.7f);

        String jsonBody = objectMapper.writeValueAsString(requestBody);
        String response = sendRequest(imageToImageUrl, jsonBody);
        
        Map<String, Object> result = objectMapper.readValue(response, Map.class);
        if (result.containsKey("data") && result.get("data") instanceof Map) {
            Map<String, Object> data = (Map<String, Object>) result.get("data");
            return (String) data.get("image_url");
        }
        
        throw new RuntimeException("图生图失败: " + response);
    }

    public String textToVideo(String prompt, Integer duration, String resolution) throws IOException, InterruptedException {
        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("prompt", prompt);
        requestBody.put("duration", duration != null ? duration : 10);
        requestBody.put("resolution", resolution != null ? resolution : "1080p");

        String jsonBody = objectMapper.writeValueAsString(requestBody);
        String response = sendRequest(textToVideoUrl, jsonBody);
        
        Map<String, Object> result = objectMapper.readValue(response, Map.class);
        if (result.containsKey("data") && result.get("data") instanceof Map) {
            Map<String, Object> data = (Map<String, Object>) result.get("data");
            return (String) data.get("video_url");
        }
        
        throw new RuntimeException("文生视频失败: " + response);
    }

    public String imageToVideo(java.util.List<String> imageUrls, Integer duration, String resolution) throws IOException, InterruptedException {
        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("image_urls", imageUrls);
        requestBody.put("duration", duration != null ? duration : 10);
        requestBody.put("resolution", resolution != null ? resolution : "1080p");

        String jsonBody = objectMapper.writeValueAsString(requestBody);
        String response = sendRequest(imageToVideoUrl, jsonBody);
        
        Map<String, Object> result = objectMapper.readValue(response, Map.class);
        if (result.containsKey("data") && result.get("data") instanceof Map) {
            Map<String, Object> data = (Map<String, Object>) result.get("data");
            return (String) data.get("video_url");
        }
        
        throw new RuntimeException("图生视频失败: " + response);
    }

    private String sendRequest(String url, String jsonBody) throws IOException, InterruptedException {
        String auth = Base64.getEncoder().encodeToString((apiKey + ":" + apiSecret).getBytes());
        
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Authorization", "Basic " + auth)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        
        log.info("豆包API响应: status={}, body={}", response.statusCode(), response.body());
        
        if (response.statusCode() != 200) {
            throw new RuntimeException("API请求失败: " + response.statusCode() + " - " + response.body());
        }
        
        return response.body();
    }
}