package com.xixi.manjuagent.model;

import com.xixi.manjuagent.service.MinioService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.*;

@Component
@Slf4j
public class JimengModel implements AiModel {

    @Value("${models.jimeng.api-url:https://ark.cn-beijing.volces.com/api/v3}")
    private String apiUrl;

    @Value("${models.jimeng.api-key:}")
    private String apiKey;

    @Value("${models.jimeng.model-id:doubao-seedream-2-0-t2i}")
    private String modelId;

    @Value("${models.jimeng.model-i2i-id:doubao-seedream-4-5-251128}")
    private String modelI2iId;

    @Value("${models.jimeng.enabled:true}")
    private boolean enabled;

    @Value("${models.jimeng.video-api-key:}")
    private String videoApiKey;

    @Value("${models.jimeng.video-model-id:doubao-seedance-1-0-pro-fast-251015}")
    private String videoModelId;

    private final RestTemplate restTemplate;
    private final MinioService minioService;

    public JimengModel(MinioService minioService) {
        this.restTemplate = new RestTemplate();
        this.minioService = minioService;
    }

    @Override
    public String getName() {
        return "jimeng";
    }

    @Override
    public String getDisplayName() {
        return "即梦AI";
    }

    @Override
    public String getDescription() {
        return "字节跳动旗下AI创意平台，基于火山引擎API，支持文生图、图生视频";
    }

    @Override
    public boolean isEnabled() {
        return enabled && apiKey != null && !apiKey.isEmpty();
    }

    @Override
    public List<String> getCapabilities() {
        return Arrays.asList("textToImage", "imageToImage", "imageToVideo", "scriptGenerator");
    }

    /**
     * 火山引擎API通用调用方法 (用于文本生成)
     */
    private String callVolcengineChatApi(List<Map<String, String>> messages) {
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.set("Authorization", "Bearer " + apiKey);

            Map<String, Object> requestBody = new HashMap<>();
            requestBody.put("model", "doubao-vision-lite");
            requestBody.put("messages", messages);
            requestBody.put("stream", false);

            HttpEntity<Map<String, Object>> request = new HttpEntity<>(requestBody, headers);

            ResponseEntity<Map> response = restTemplate.postForEntity(
                    apiUrl + "/chat/completions",
                    request,
                    Map.class
            );

            if (response.getBody() != null) {
            Object choicesObj = response.getBody().get("choices");
            if (choicesObj instanceof List) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> choices = (List<Map<String, Object>>) choicesObj;
                if (choices != null && !choices.isEmpty()) {
                    Map<String, Object> message = (Map<String, Object>) choices.get(0).get("message");
                    return (String) message.get("content");
                }
            }
        }
        return null;
        } catch (Exception e) {
            log.error("火山引擎API调用失败", e);
            return null;
        }
    }

    /**
     * 将分辨率参数映射为Seedream API要求的格式
     * 火山引擎要求最小像素为 3686400 (即 1920x1920)
     */
    private String mapResolution(String resolution) {
        if (resolution == null) return "1920x1920";
        return switch (resolution.trim()) {
            case "1:1" -> "1920x1920";
            case "16:9" -> "2560x1440";
            case "9:16" -> "1440x2560";
            case "4:3" -> "2560x1920";
            case "3:4" -> "1920x2560";
            case "1024x1024", "2k" -> "1920x1920";
            case "4k" -> "3840x2160";
            default -> {
                if (resolution.matches("\\d+x\\d+")) {
                    String[] parts = resolution.split("x");
                    int width = Integer.parseInt(parts[0]);
                    int height = Integer.parseInt(parts[1]);
                    int pixels = width * height;
                    if (pixels < 3686400) {
                        yield "1920x1920";
                    }
                    yield resolution;
                }
                yield "1920x1920";
            }
        };
    }

    @SuppressWarnings("unchecked")
    @Override
    public String generateImage(Map<String, Object> params) {
        System.out.println("[TRACE-JM] generateImage 入口: params=" + params);
        String prompt = (String) params.get("prompt");
        String style = params.get("style") != null ? (String) params.get("style") : null;
        String resolution = params.get("resolution") != null ? (String) params.get("resolution") : "1:1";
        String size = mapResolution(resolution);
        @SuppressWarnings("unchecked")
        List<String> referenceImages = (List<String>) params.get("referenceImages");

        // 判断是否有参考图片
        boolean hasReference = referenceImages != null && !referenceImages.isEmpty();

        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.set("Authorization", "Bearer " + apiKey);

            Map<String, Object> requestBody = new HashMap<>();
            
            if (hasReference) {
                // 图生图模式：使用专门的图生图模型
                System.out.println("[TRACE-JM] ===== 图生图模式 ===== ");
                
                // 收集参考图片（转换为base64）
                List<String> refB64List = new ArrayList<>();
                for (int i = 0; i < referenceImages.size(); i++) {
                    String refImg = referenceImages.get(i);
                    String b64;
                    if (refImg.startsWith("data:image")) {
                        int commaIdx = refImg.indexOf(',');
                        b64 = commaIdx > 0 ? refImg.substring(commaIdx + 1) : refImg;
                        System.out.println("[TRACE-JM] 参考图" + (i + 1) + ": data:image格式，已提取base64");
                    } else if (refImg.startsWith("http://") || refImg.startsWith("https://")) {
                        // HTTP URL → 优先通过MinIO SDK直接下载，回退到HTTP下载
                        try {
                            System.out.println("[TRACE-JM] 参考图" + (i + 1) + ": 正在下载URL: " + refImg.substring(0, Math.min(50, refImg.length())) + "...");
                            byte[] downloaded = null;
                            // 优先尝试 MinIO SDK 直接下载（更可靠，不受网络/URL过期影响）
                            try {
                                downloaded = minioService.tryDownloadFromMinioUrl(refImg);
                            } catch (Exception minioEx) {
                                System.out.println("[TRACE-JM] 参考图" + (i + 1) + ": MinIO直接下载失败: " + minioEx.getMessage());
                            }
                            // 回退到 HTTP 下载
                            if (downloaded == null) {
                                downloaded = restTemplate.getForObject(refImg, byte[].class);
                            }
                            if (downloaded != null && downloaded.length > 0) {
                                b64 = Base64.getEncoder().encodeToString(downloaded);
                                System.out.println("[TRACE-JM] 参考图" + (i + 1) + ": 下载成功，大小=" + downloaded.length + "字节，base64长度=" + b64.length());
                            } else {
                                throw new RuntimeException("图片无法使用：第" + (i + 1) + "张参考图片下载为空，请检查图片是否有效或已删除");
                            }
                        } catch (Exception e) {
                            throw new RuntimeException("图片无法使用：第" + (i + 1) + "张参考图片下载失败 — " + e.getMessage(), e);
                        }
                    } else {
                        b64 = refImg;
                        System.out.println("[TRACE-JM] 参考图" + (i + 1) + ": 已为base64格式");
                    }
                    refB64List.add(b64);
                }
                
                if (refB64List.isEmpty()) {
                    throw new RuntimeException("图片引用失败：所有参考图片都无法加载，请检查图片是否有效或已删除");
                } else {
                    // 图生图API参数
                    requestBody.put("model", modelI2iId);
                    // 火山引擎API要求带 data URI 前缀
                    requestBody.put("image", "data:image/png;base64," + refB64List.get(0));
                    if (refB64List.size() > 1) {
                        List<String> prefixedImages = new ArrayList<>();
                        for (String b64 : refB64List.subList(1, refB64List.size())) {
                            prefixedImages.add("data:image/png;base64," + b64);
                        }
                        requestBody.put("images", prefixedImages);
                    }
                    // 风格参数合并到提示词中（API不支持单独的style字段）
                    String fullPrompt = (style != null && !style.isEmpty()) ? style + "风格：" + prompt : prompt;
                    requestBody.put("prompt", fullPrompt);
                    requestBody.put("size", size);

                    System.out.println("[TRACE-JM] 调用火山引擎图生图API:");
                    System.out.println("[TRACE-JM]   - 模型: " + modelI2iId);
                    System.out.println("[TRACE-JM]   - 提示词: " + fullPrompt.substring(0, Math.min(50, fullPrompt.length())) + "...");
                    System.out.println("[TRACE-JM]   - 参考图数量: " + refB64List.size());
                    System.out.println("[TRACE-JM]   - 尺寸: " + size);
                    
                    HttpEntity<Map<String, Object>> request = new HttpEntity<>(requestBody, headers);
                    ResponseEntity<Map> response = restTemplate.postForEntity(
                            apiUrl + "/images/generations",
                            request,
                            Map.class
                    );
                    
                    System.out.println("[TRACE-JM] 图生图API响应: status=" + response.getStatusCode());
                    
                    if (response.getBody() != null) {
                        String resultUrl = extractImageUrlFromResponse(response.getBody());
                        if (resultUrl != null) {
                            System.out.println("[TRACE-JM] 图生图成功！结果URL: " + resultUrl);
                            return resultUrl;
                        }
                    }
                    throw new RuntimeException("图生图失败：API返回结果为空");
                }
            }
            
            // 文生图模式（没有参考图）
            System.out.println("[TRACE-JM] ===== 文生图模式 ===== ");
            requestBody.clear();
            requestBody.put("model", modelId);
            requestBody.put("prompt", prompt);
            requestBody.put("size", size);
            requestBody.put("n", 1);
            
            System.out.println("[TRACE-JM] 调用火山引擎文生图API:");
            System.out.println("[TRACE-JM]   - 模型: " + modelId);
            System.out.println("[TRACE-JM]   - 提示词: " + prompt.substring(0, Math.min(50, prompt.length())) + "...");
            System.out.println("[TRACE-JM]   - 尺寸: " + size);
            
            HttpEntity<Map<String, Object>> request = new HttpEntity<>(requestBody, headers);
            ResponseEntity<Map> response = restTemplate.postForEntity(
                    apiUrl + "/images/generations",
                    request,
                    Map.class
            );
            
            System.out.println("[TRACE-JM] 文生图API响应: status=" + response.getStatusCode());
            
            if (response.getBody() != null) {
                String resultUrl = extractImageUrlFromResponse(response.getBody());
                if (resultUrl != null) {
                    System.out.println("[TRACE-JM] 文生图成功！结果URL: " + resultUrl);
                    return resultUrl;
                }
            }
            
        } catch (Exception e) {
            System.out.println("[TRACE-JM] !!! 图片生成API失败 !!!");
            System.out.println("[TRACE-JM] 异常类型: " + e.getClass().getName());
            System.out.println("[TRACE-JM] 异常消息: " + e.getMessage());
            if (e instanceof org.springframework.web.client.HttpClientErrorException httpErr) {
                System.out.println("[TRACE-JM] HTTP状态码: " + httpErr.getStatusCode());
                System.out.println("[TRACE-JM] 响应体: " + httpErr.getResponseBodyAsString());
            }
            e.printStackTrace();

            // 如果有参考图，说明用户要做图生图，直接抛出异常；文生图失败也直接抛出异常
            throw new RuntimeException(hasReference ? "图生图失败：" + e.getMessage() : "文生图失败：" + e.getMessage(), e);
        }

        // 降级：尝试通过chat API用文字描述生成"图片概念"，然后生成一个占位图
        System.out.println("[TRACE-JM] 图片API不可用，使用chat API生成图片概念...");
        String imagePrompt = (style != null && !style.isEmpty())
                ? String.format("请描述一个%s风格的画面：%s", style, prompt)
                : prompt;

        List<Map<String, String>> messages = Arrays.asList(
                Map.of("role", "system", "content", "你是一个专业的AI绘画助手。"),
                Map.of("role", "user", "content", imagePrompt)
        );

        String description = callVolcengineChatApi(messages);
        if (description == null) {
            // 完全失败，返回占位图
            String placeholder = "https://picsum.photos/seed/"
                    + UUID.randomUUID().toString().substring(0, 8)
                    + "/1024/1024";
            System.out.println("[TRACE-JM] 使用占位图: " + placeholder);
            return placeholder;
        }

        System.out.println("[TRACE-JM] 图片概念: " + description.substring(0, Math.min(100, description.length())) + "...");

        // 用描述中的关键词尝试再次生成
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.set("Authorization", "Bearer " + apiKey);

            Map<String, Object> requestBody2 = new HashMap<>();
            requestBody2.put("model", modelId);
            requestBody2.put("prompt", description.substring(0, Math.min(500, description.length())));
            requestBody2.put("size", size);
            requestBody2.put("n", 1);

            HttpEntity<Map<String, Object>> request2 = new HttpEntity<>(requestBody2, headers);

            ResponseEntity<Map> response2 = restTemplate.postForEntity(
                    apiUrl + "/images/generations",
                    request2,
                    Map.class
            );

            if (response2.getBody() != null) {
                String resultUrl = extractImageUrlFromResponse(response2.getBody());
                if (resultUrl != null) {
                    return resultUrl;
                }
            }
        } catch (Exception e) {
            System.out.println("[TRACE-JM] 二次尝试也失败: " + e.getMessage());
        }

        // 最终降级
        String placeholder = "https://picsum.photos/seed/"
                + UUID.randomUUID().toString().substring(0, 8)
                + "/1024/1024";
        System.out.println("[TRACE-JM] 最终降级占位图: " + placeholder);
        return placeholder;
    }
    
    /**
     * 从API响应中提取图片URL
     */
    private String extractImageUrlFromResponse(Map<String, Object> responseBody) {
        try {
            Object dataObj = responseBody.get("data");
            if (dataObj instanceof List) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> dataList = (List<Map<String, Object>>) dataObj;
                if (dataList != null && !dataList.isEmpty()) {
                    Map<String, Object> imageData = dataList.get(0);
                    String imageUrl = (String) imageData.get("url");

                    if (imageUrl != null && !imageUrl.isEmpty()) {
                        System.out.println("[TRACE-JM] 图片生成成功，URL=" + imageUrl);
                        // 下载并存到MinIO
                        try {
                            String minioUrl = minioService.uploadFromUrl(imageUrl, "png");
                            System.out.println("[TRACE-JM] 已存储到MinIO: " + minioUrl);
                            return minioUrl;
                        } catch (Exception e) {
                            System.out.println("[TRACE-JM] MinIO不可用，使用CDN临时链接: " + e.getMessage());
                            return imageUrl;
                        }
                    }

                    // 检查是否有base64数据
                    String b64Json = (String) imageData.get("b64_json");
                    if (b64Json != null && !b64Json.isEmpty()) {
                        System.out.println("[TRACE-JM] 图片生成成功(base64)，存储...");
                        byte[] imageBytes = Base64.getDecoder().decode(b64Json);
                        try {
                            String minioUrl = minioService.uploadBytes(imageBytes, "png");
                            System.out.println("[TRACE-JM] base64图片已存储到MinIO: " + minioUrl);
                            return minioUrl;
                        } catch (Exception e) {
                            System.out.println("[TRACE-JM] MinIO不可用，使用base64 data URL: " + e.getMessage());
                            return "data:image/png;base64," + b64Json;
                        }
                    }
                }
            } else if (dataObj instanceof Map) {
                // data 是 Map 而不是 List 的情况
                @SuppressWarnings("unchecked")
                Map<String, Object> imageData = (Map<String, Object>) dataObj;
                String imageUrl = (String) imageData.get("url");
                if (imageUrl != null && !imageUrl.isEmpty()) {
                    System.out.println("[TRACE-JM] 图片生成成功(单对象)，URL=" + imageUrl);
                    try {
                        String minioUrl = minioService.uploadFromUrl(imageUrl, "png");
                        return minioUrl;
                    } catch (Exception e) {
                        return imageUrl;
                    }
                }
            }
        } catch (Exception e) {
            System.out.println("[TRACE-JM] 提取图片URL失败: " + e.getMessage());
        }
        return null;
    }

    @Override
    public String transformImage(Map<String, Object> params) {
        System.out.println("[TRACE-JM] transformImage: params=" + params);
        String imageUrl = (String) params.get("imageUrl");
        String prompt = (String) params.get("prompt");
        String style = params.get("style") != null ? (String) params.get("style") : null;

        Map<String, Object> imgParams = new HashMap<>(params);
        String imgPrompt = (style != null && !style.isEmpty()) ? "将图片转换为" + style + "风格：" + prompt : prompt;
        imgParams.put("prompt", imgPrompt);

        // 确保 imageUrl 被注入到 referenceImages，这样 generateImage 才能识别为图生图模式
        if (imageUrl != null && !imageUrl.isEmpty()) {
            @SuppressWarnings("unchecked")
            List<String> refs = (List<String>) imgParams.get("referenceImages");
            if (refs == null) {
                refs = new java.util.ArrayList<>();
                imgParams.put("referenceImages", refs);
            }
            if (!refs.contains(imageUrl)) {
                refs.add(0, imageUrl);
            }
        }

        return generateImage(imgParams);
    }

    @Override
    public String createVideo(Map<String, Object> params) {
        System.out.println("[TRACE-JM] createVideo(图生视频): params=" + params);
        @SuppressWarnings("unchecked")
        List<String> imageUrls = (List<String>) params.get("imageUrls");
        if (imageUrls == null || imageUrls.isEmpty()) {
            imageUrls = (List<String>) params.get("referenceImages");
        }

        if (imageUrls == null || imageUrls.isEmpty()) {
            throw new RuntimeException("图生视频失败：未提供参考图片，请上传图片后重试");
        }

        String prompt = params.get("prompt") != null ? (String) params.get("prompt") : "";
        int duration = params.get("duration") != null ? ((Number) params.get("duration")).intValue() : 5;
        String resolution = params.get("resolution") != null ? (String) params.get("resolution") : "720p";

        // 校验所有参考图片URL可访问（不下载base64，API直接接收URL）
        for (int i = 0; i < imageUrls.size(); i++) {
            String imgUrl = imageUrls.get(i);
            System.out.println("[TRACE-JM] 校验参考图片" + (i + 1) + ": " + imgUrl.substring(0, Math.min(80, imgUrl.length())) + "...");
            if (imgUrl == null || imgUrl.isEmpty()) {
                throw new RuntimeException("图片加载失败：第" + (i + 1) + "张参考图片URL为空");
            }
            if (imgUrl.startsWith("data:image")) {
                throw new RuntimeException("图片加载失败：第" + (i + 1) + "张参考图片为本地base64数据，不支持直接传给视频API，请先上传到MinIO");
            }
            if (imgUrl.startsWith("http://") || imgUrl.startsWith("https://")) {
                try {
                    byte[] downloaded = null;
                    try {
                        downloaded = minioService.tryDownloadFromMinioUrl(imgUrl);
                    } catch (Exception e) {
                        System.out.println("[TRACE-JM] MinIO直接下载失败: " + e.getMessage());
                    }
                    if (downloaded == null) {
                        downloaded = restTemplate.getForObject(imgUrl, byte[].class);
                    }
                    if (downloaded == null || downloaded.length == 0) {
                        throw new RuntimeException("图片加载失败：第" + (i + 1) + "张参考图片无法读取，请检查图片是否有效或已删除");
                    }
                    System.out.println("[TRACE-JM] 参考图片" + (i + 1) + "校验通过，大小=" + downloaded.length + "字节");
                } catch (RuntimeException e) {
                    throw e;
                } catch (Exception e) {
                    throw new RuntimeException("图片加载失败：第" + (i + 1) + "张参考图片下载异常 — " + e.getMessage(), e);
                }
            }
        }

        // 构建 content 数组
        List<Map<String, Object>> contentList = new ArrayList<>();
        Map<String, Object> textContent = new HashMap<>();
        textContent.put("type", "text");
        textContent.put("text", prompt);
        contentList.add(textContent);

        // 添加参考图片（自动处理本地MinIO地址）
        int validImageCount = 0;
        for (String imgUrl : imageUrls) {
            if (imgUrl == null || imgUrl.trim().isEmpty()) {
                continue;
            }
            
            // 如果是本地MinIO地址，使用base64方式传递
            if (imgUrl.contains("localhost:9000") || imgUrl.contains("minio:9000")) {
                try {
                    java.net.URL url = new java.net.URL(imgUrl);
                    String path = url.getPath();
                    if (path != null && path.startsWith("/")) {
                        String[] parts = path.substring(1).split("/", 2);
                        if (parts.length == 2) {
                            String bucketName = parts[0];
                            String objectName = parts[1];
                            
                            // 从MinIO下载图片
                            byte[] imageBytes = minioService.downloadBytes(bucketName, objectName);
                            
                            // 转换为base64
                            String base64Image = Base64.getEncoder().encodeToString(imageBytes);
                            
                            // 使用base64格式传递图片
                            Map<String, Object> imageContent = new HashMap<>();
                            imageContent.put("type", "image_url");
                            Map<String, Object> imageUrlObj = new HashMap<>();
                            imageUrlObj.put("url", "data:image/png;base64," + base64Image);
                            imageContent.put("image_url", imageUrlObj);
                            contentList.add(imageContent);
                            validImageCount++;
                            
                            System.out.println("[TRACE-JM] 本地MinIO图片已转换为base64，大小=" + imageBytes.length + "字节");
                        }
                    }
                } catch (Exception e) {
                    throw new RuntimeException("图片无法使用：无法从本地MinIO读取图片(" + imgUrl + "): " + e.getMessage(), e);
                }
            } else {
                // 添加外部可访问的图片URL
                Map<String, Object> imageContent = new HashMap<>();
                imageContent.put("type", "image_url");
                Map<String, Object> imageUrlObj = new HashMap<>();
                imageUrlObj.put("url", imgUrl);
                imageContent.put("image_url", imageUrlObj);
                contentList.add(imageContent);
                validImageCount++;
            }
        }
        
        // 如果没有有效的图片，直接报错
        if (validImageCount == 0 && !imageUrls.isEmpty()) {
            throw new RuntimeException("图片无法使用：所有引用的图片都无法处理");
        }

        return executeVideoTask(contentList, duration, resolution, "图生视频");
    }

    /**
     * 提交视频生成任务并轮询直到完成
     */
    /**
     * 获取视频生成使用的API Key（优先用视频专用Key，没有则用默认Key）
     */
    private String getVideoApiKey() {
        return (videoApiKey != null && !videoApiKey.isEmpty()) ? videoApiKey : apiKey;
    }

    private String executeVideoTask(List<Map<String, Object>> contentList, int duration, String resolution, String taskType) {
        String effectiveKey = getVideoApiKey();
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.set("Authorization", "Bearer " + effectiveKey);

            Map<String, Object> requestBody = new HashMap<>();
            requestBody.put("model", videoModelId);
            requestBody.put("content", contentList);

            Map<String, Object> parameters = new HashMap<>();
            parameters.put("resolution", resolution != null ? resolution : "720p");
            parameters.put("duration", duration > 0 ? duration : 5);
            parameters.put("camerafixed", false);
            parameters.put("watermark", true);
            requestBody.put("parameters", parameters);

            String fullUrl = apiUrl + "/contents/generations/tasks";
            String maskedKey = effectiveKey != null && effectiveKey.length() > 8
                    ? effectiveKey.substring(0, 8) + "****"
                    : "****";
            System.out.println("[TRACE-JM] 提交" + taskType + "任务: model=" + videoModelId
                    + ", URL=" + fullUrl + ", apiKey=" + maskedKey
                    + ", duration=" + duration + "s, resolution=" + resolution
                    + ", content项数=" + contentList.size());

            HttpEntity<Map<String, Object>> request = new HttpEntity<>(requestBody, headers);

            @SuppressWarnings("unchecked")
            ResponseEntity<Map> response = restTemplate.postForEntity(
                    apiUrl + "/contents/generations/tasks",
                    request,
                    Map.class
            );

            System.out.println("[TRACE-JM] 提交任务响应: status=" + response.getStatusCode()
                    + ", body=" + response.getBody());

            if (response.getBody() == null) {
                throw new RuntimeException(taskType + "失败：提交任务返回为空");
            }

            // 提取任务ID
            Object taskIdObj = response.getBody().get("id");
            if (taskIdObj == null) {
                throw new RuntimeException(taskType + "失败：未获取到任务ID，响应: " + response.getBody());
            }
            String taskId = taskIdObj.toString();
            System.out.println("[TRACE-JM] 任务已提交，taskId=" + taskId);

            // 轮询任务状态
            return pollVideoTask(taskId, taskType);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            System.out.println("[TRACE-JM] " + taskType + "提交异常: " + e.getClass().getName() + ": " + e.getMessage());
            if (e instanceof org.springframework.web.client.HttpClientErrorException httpErr) {
                System.out.println("[TRACE-JM] HTTP状态码: " + httpErr.getStatusCode());
                System.out.println("[TRACE-JM] 响应体: " + httpErr.getResponseBodyAsString());
            }
            throw new RuntimeException(taskType + "失败：" + e.getMessage(), e);
        }
    }

    /**
     * 轮询视频生成任务，直到完成或超时
     */
    private String pollVideoTask(String taskId, String taskType) {
        int maxAttempts = 120; // 最多轮询120次
        int pollIntervalMs = 3000; // 每3秒轮询一次

        String effectiveKey = getVideoApiKey();
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            try {
                HttpHeaders headers = new HttpHeaders();
                headers.set("Authorization", "Bearer " + effectiveKey);

                HttpEntity<Void> request = new HttpEntity<>(headers);

                @SuppressWarnings("unchecked")
                ResponseEntity<Map> response = restTemplate.exchange(
                        apiUrl + "/contents/generations/tasks/" + taskId,
                        org.springframework.http.HttpMethod.GET,
                        request,
                        Map.class
                );

                if (response.getBody() == null) {
                    throw new RuntimeException(taskType + "失败：查询任务返回为空");
                }

                String status = (String) response.getBody().get("status");
                System.out.println("[TRACE-JM] 任务" + taskId + " 状态(" + (attempt + 1) + "/" + maxAttempts + "): " + status
                        + ", body=" + response.getBody());

                if ("succeeded".equals(status) || "completed".equals(status) || "done".equals(status)) {
                    // 提取视频URL
                    String videoUrl = extractVideoUrlFromTaskResponse(response.getBody());
                    if (videoUrl == null) {
                        throw new RuntimeException(taskType + "失败：任务已完成但未获取到视频URL，响应: " + response.getBody());
                    }
                    System.out.println("[TRACE-JM] " + taskType + "成功，视频URL=" + videoUrl);
                    
                    // 尝试将视频存储到MinIO（带重试）
                    String minioUrl = uploadVideoWithRetry(videoUrl);
                    if (minioUrl != null) {
                        System.out.println("[TRACE-JM] 视频已存储到MinIO: " + minioUrl);
                        return minioUrl;
                    } else {
                        throw new RuntimeException(taskType + "失败：视频存储到MinIO失败");
                    }
                }

                if ("failed".equals(status) || "error".equals(status) || "cancelled".equals(status)) {
                    String errorMsg = response.getBody().toString();
                    throw new RuntimeException(taskType + "失败：任务状态为 " + status + "，响应: " + errorMsg);
                }

                // 等待后继续轮询
                Thread.sleep(pollIntervalMs);
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                if (attempt >= maxAttempts - 1) {
                    throw new RuntimeException(taskType + "失败：轮询超时或异常 - " + e.getMessage(), e);
                }
                System.out.println("[TRACE-JM] 轮询异常(将重试): " + e.getMessage());
                try {
                    Thread.sleep(pollIntervalMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException(taskType + "失败：轮询被中断", ie);
                }
            }
        }

        throw new RuntimeException(taskType + "失败：轮询超时(" + (maxAttempts * pollIntervalMs / 1000) + "秒)，任务ID: " + taskId);
    }

    /**
     * 从任务响应中提取视频URL
     */
    @SuppressWarnings("unchecked")
    private String extractVideoUrlFromTaskResponse(Map<String, Object> response) {
        // 尝试多种可能的响应格式
        // 格式1: { "output": { "video_url": "..." } }
        Map<String, Object> output = (Map<String, Object>) response.get("output");
        if (output != null) {
            String videoUrl = (String) output.get("video_url");
            if (videoUrl != null && !videoUrl.isEmpty()) return videoUrl;
            videoUrl = (String) output.get("url");
            if (videoUrl != null && !videoUrl.isEmpty()) return videoUrl;
        }

        // 格式2: { "content": [{ "type": "video_url", "video_url": { "url": "..." } }] }
        Object contentObj = response.get("content");
        if (contentObj instanceof List) {
            List<Map<String, Object>> content = (List<Map<String, Object>>) contentObj;
            if (content != null) {
                for (Map<String, Object> item : content) {
                    if ("video_url".equals(item.get("type"))) {
                        Map<String, Object> videoUrlObj = (Map<String, Object>) item.get("video_url");
                        if (videoUrlObj != null) {
                            String videoUrl = (String) videoUrlObj.get("url");
                            if (videoUrl != null && !videoUrl.isEmpty()) return videoUrl;
                        }
                    }
                }
            }
        } else if (contentObj instanceof Map) {
            // content 是 Map 而不是 List 的情况
            Map<String, Object> contentMap = (Map<String, Object>) contentObj;
            
            // 格式: {"video_url": "https://..."}
            String directVideoUrl = (String) contentMap.get("video_url");
            if (directVideoUrl != null && !directVideoUrl.isEmpty()) {
                return directVideoUrl;
            }
            
            // 格式: {"type": "video_url", "video_url": {"url": "..."}}
            if ("video_url".equals(contentMap.get("type"))) {
                Map<String, Object> videoUrlObj = (Map<String, Object>) contentMap.get("video_url");
                if (videoUrlObj != null) {
                    String videoUrl = (String) videoUrlObj.get("url");
                    if (videoUrl != null && !videoUrl.isEmpty()) return videoUrl;
                }
            }
        }

        // 格式3: { "result": { "url": "..." } }
        Map<String, Object> result = (Map<String, Object>) response.get("result");
        if (result != null) {
            String videoUrl = (String) result.get("url");
            if (videoUrl != null && !videoUrl.isEmpty()) return videoUrl;
        }

        // 格式4: 直接在根节点
        String videoUrl = (String) response.get("video_url");
        if (videoUrl != null && !videoUrl.isEmpty()) return videoUrl;
        videoUrl = (String) response.get("url");
        if (videoUrl != null && !videoUrl.isEmpty()) return videoUrl;

        return null;
    }

    /**
     * 将视频上传到MinIO（带重试机制）
     */
    private String uploadVideoWithRetry(String videoUrl) {
        int maxRetries = 5;
        long retryDelayMs = 3000;
        
        for (int attempt = 1; attempt <= maxRetries; attempt++) {
            try {
                String minioUrl = minioService.uploadFromUrl(videoUrl, "mp4");
                if (minioUrl != null && !minioUrl.isEmpty()) {
                    return minioUrl;
                }
            } catch (Exception e) {
                System.out.println("[TRACE-JM] 视频存储到MinIO失败(第" + attempt + "次尝试): " + e.getMessage());
            }
            
            if (attempt < maxRetries) {
                System.out.println("[TRACE-JM] " + retryDelayMs + "ms后重试...");
                try {
                    Thread.sleep(retryDelayMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        
        System.out.println("[TRACE-JM] 视频存储到MinIO失败(已重试" + maxRetries + "次)");
        return null;
    }

    @Override
    public String createVideoFromScript(Map<String, Object> params) {
        System.out.println("[TRACE-JM] createVideoFromScript(文生视频): params=" + params);
        String prompt = (String) params.get("prompt");
        String style = params.get("style") != null ? (String) params.get("style") : null;
        int duration = params.get("duration") != null ? ((Number) params.get("duration")).intValue() : 5;
        String resolution = params.get("resolution") != null ? (String) params.get("resolution") : "720p";

        if (prompt == null || prompt.isEmpty()) {
            throw new RuntimeException("文生视频失败：未提供视频描述文本");
        }

        String videoPrompt = (style != null && !style.isEmpty()) ? prompt + "，风格：" + style : prompt;

        // 构建 content 数组（文生视频只有 text）
        List<Map<String, Object>> contentList = new ArrayList<>();
        Map<String, Object> textContent = new HashMap<>();
        textContent.put("type", "text");
        textContent.put("text", videoPrompt);
        contentList.add(textContent);

        return executeVideoTask(contentList, duration, resolution, "文生视频");
    }

    @Override
    public String generateScript(Map<String, Object> params) {
        System.out.println("[TRACE-JM] generateScript: params=" + params);
        String theme = (String) params.get("theme");
        String style = params.get("style") != null ? (String) params.get("style") : null;

        List<Map<String, String>> messages = Arrays.asList(
                Map.of("role", "system", "content", "你是一个专业的漫画脚本创作助手，擅长创作精彩的漫画剧本。"),
                Map.of("role", "user", "content",
                        String.format("请创作一个主题为\"%s\"的%s风格漫画脚本，包含分镜描述和对话。", theme, style))
        );

        String result = callVolcengineChatApi(messages);
        if (result == null) {
            result = String.format(
                    "{\"theme\":\"%s\",\"style\":\"%s\",\"episodes\":1,\"scenes\":[" +
                    "{\"scene\":1,\"description\":\"%s - 开场场景\"}]}",
                    theme, style, theme);
        }

        System.out.println("[TRACE-JM] generateScript 完成");
        return result;
    }

    @Override
    public String generateText(Map<String, Object> params) {
        System.out.println("[TRACE-JM] generateText: params=" + params);
        String prompt = (String) params.getOrDefault("prompt",
                params.getOrDefault("question",
                        params.getOrDefault("input", "请提供输入")));

        List<Map<String, String>> messages = Arrays.asList(
                Map.of("role", "system", "content", "你是一个专业的AI助手。"),
                Map.of("role", "user", "content", prompt)
        );

        String result = callVolcengineChatApi(messages);
        if (result == null) {
            result = "基于提示词:\"" + prompt + "\"\n\n生成的文本内容...";
        }

        return result;
    }

    /**
     * 图片解析/视觉问答：分析图片内容，回答问题
     */
    public String analyzeImage(Map<String, Object> params) {
        System.out.println("[TRACE-JM] analyzeImage: params=" + params);
        String imageUrl = (String) params.get("imageUrl");
        String question = (String) params.getOrDefault("question", "请描述这张图片的内容");

        if (imageUrl == null || imageUrl.isEmpty()) {
            throw new RuntimeException("图片解析失败：未提供图片URL");
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Authorization", "Bearer " + apiKey);

        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("model", "doubao-vision-lite");

        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(Map.of("role", "user", "content", question));

        // 下载图片并转为base64
        String imageBase64;
        if (imageUrl.startsWith("data:image")) {
            int commaIdx = imageUrl.indexOf(',');
            imageBase64 = commaIdx > 0 ? imageUrl.substring(commaIdx + 1) : imageUrl;
        } else if (imageUrl.startsWith("http://") || imageUrl.startsWith("https://")) {
            try {
                byte[] downloaded = restTemplate.getForObject(imageUrl, byte[].class);
                if (downloaded == null || downloaded.length == 0) {
                    throw new RuntimeException("图片解析失败：图片下载为空 — " + imageUrl);
                }
                imageBase64 = Base64.getEncoder().encodeToString(downloaded);
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new RuntimeException("图片解析失败：图片下载异常 — " + e.getMessage(), e);
            }
        } else {
            imageBase64 = imageUrl;
        }

        messages.add(Map.of("role", "user", "content", "data:image/png;base64," + imageBase64));

        requestBody.put("messages", messages);
        requestBody.put("stream", false);

        System.out.println("[TRACE-JM] 调用火山引擎视觉问答API: model=doubao-vision-lite");

        HttpEntity<Map<String, Object>> request = new HttpEntity<>(requestBody, headers);

        try {
            ResponseEntity<Map> response = restTemplate.postForEntity(
                    apiUrl + "/chat/completions",
                    request,
                    Map.class
            );

            if (response.getBody() != null) {
                Object choicesObj = response.getBody().get("choices");
                if (choicesObj instanceof List) {
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> choices = (List<Map<String, Object>>) choicesObj;
                    if (choices != null && !choices.isEmpty()) {
                        Map<String, Object> message = (Map<String, Object>) choices.get(0).get("message");
                        String content = (String) message.get("content");
                        System.out.println("[TRACE-JM] 图片解析成功: " + content.substring(0, Math.min(100, content.length())) + "...");
                        return content;
                    }
                }
            }
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            System.out.println("[TRACE-JM] 图片解析API调用异常: " + e.getMessage());
            if (e instanceof org.springframework.web.client.HttpClientErrorException httpErr) {
                System.out.println("[TRACE-JM] HTTP状态码: " + httpErr.getStatusCode());
                System.out.println("[TRACE-JM] 响应体: " + httpErr.getResponseBodyAsString());
            }
            throw new RuntimeException("图片解析失败：API调用异常 — " + e.getMessage(), e);
        }

        throw new RuntimeException("图片解析失败：API返回结果为空");
    }

    /**
     * 视频解析：分析视频内容
     */
    public String analyzeVideo(Map<String, Object> params) {
        System.out.println("[TRACE-JM] analyzeVideo: params=" + params);
        String videoUrl = (String) params.get("videoUrl");
        String question = (String) params.getOrDefault("question", "请描述这个视频的内容");

        if (videoUrl == null || videoUrl.isEmpty()) {
            System.out.println("[TRACE-JM] 视频解析缺少视频URL");
            return "请提供视频URL";
        }

        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.set("Authorization", "Bearer " + apiKey);

            Map<String, Object> requestBody = new HashMap<>();
            requestBody.put("model", "doubao-vision-lite");
            requestBody.put("input", question);
            requestBody.put("video_url", videoUrl);

            System.out.println("[TRACE-JM] 调用火山引擎视频解析API");

            HttpEntity<Map<String, Object>> request = new HttpEntity<>(requestBody, headers);

            ResponseEntity<Map> response = restTemplate.postForEntity(
                    apiUrl + "/videos/analyze",
                    request,
                    Map.class
            );

            if (response.getBody() != null) {
                String description = (String) response.getBody().get("description");
                if (description != null && !description.isEmpty()) {
                    System.out.println("[TRACE-JM] 视频解析成功: " + description.substring(0, Math.min(100, description.length())) + "...");
                    return description;
                }
            }
        } catch (Exception e) {
            System.out.println("[TRACE-JM] 视频解析失败: " + e.getMessage());
            if (e instanceof org.springframework.web.client.HttpClientErrorException httpErr) {
                System.out.println("[TRACE-JM] HTTP状态码: " + httpErr.getStatusCode());
            }
        }

        return "视频解析失败";
    }
}
