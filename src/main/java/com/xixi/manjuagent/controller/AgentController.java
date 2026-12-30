package com.xixi.manjuagent.controller;

import com.xixi.manjuagent.agent.ManjuAgent;
import com.xixi.manjuagent.agent.ManjuMaster;
import com.xixi.manjuagent.agent.XixiAgent;
import com.xixi.manjuagent.agent.model.TaskResult;
import com.xixi.manjuagent.config.ModelsConfig;
import com.xixi.manjuagent.entity.Material;
import com.xixi.manjuagent.model.AiModel;
import com.xixi.manjuagent.model.ModelFactory;
import com.xixi.manjuagent.multiagent.AgentCoordinator;
import com.xixi.manjuagent.security.SecurityUtils;
import com.xixi.manjuagent.service.ConversationService;
import com.xixi.manjuagent.service.MaterialService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestTemplate;

import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/agent")
@Slf4j
public class AgentController {

    private final ManjuAgent manjuAgent;
    private final XixiAgent xixiAgent;
    private final ManjuMaster manjuMaster;
    private final AgentCoordinator agentCoordinator;
    private final ModelFactory modelFactory;
    private final MaterialService materialService;
    private final ConversationService conversationService;
    private final ModelsConfig modelsConfig;

    @Value("${models.default:jimeng}")
    private String defaultModelName;

    public AgentController(ManjuAgent manjuAgent, XixiAgent xixiAgent,
                          ManjuMaster manjuMaster, AgentCoordinator agentCoordinator,
                          ModelFactory modelFactory, MaterialService materialService,
                          ConversationService conversationService, ModelsConfig modelsConfig) {
        this.manjuAgent = manjuAgent;
        this.xixiAgent = xixiAgent;
        this.manjuMaster = manjuMaster;
        this.agentCoordinator = agentCoordinator;
        this.modelFactory = modelFactory;
        this.materialService = materialService;
        this.conversationService = conversationService;
        this.modelsConfig = modelsConfig;
    }

    /**
     * 主智能体接口 - 通过多智能体协作系统处理请求（支持上下文感知）
     */
    @PostMapping("/master")
    public ResponseEntity<TaskResult> masterProcess(@RequestBody Map<String, Object> request) {
        String input = (String) request.get("input");
        String modelName = (String) request.get("modelName");
        String conversationId = (String) request.get("conversationId");
        @SuppressWarnings("unchecked")
        List<String> referenceImages = (List<String>) request.get("referenceImages");

        Long userId = null;
        try {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication != null && authentication.isAuthenticated()) {
                userId = (Long) authentication.getPrincipal();
            }
        } catch (Exception e) {
            log.warn("无法获取当前用户ID: {}", e.getMessage());
        }

        System.out.println("[TRACE-CTL] ===== 收到/master请求 =====");
        System.out.println("[TRACE-CTL] input=" + input + ", modelName=" + modelName
                + ", conversationId=" + conversationId
                + ", referenceImages=" + (referenceImages != null ? referenceImages.size() + "张" : "无"));

        // 获取上下文消息（用于上下文感知）
        List<Map<String, String>> context = conversationService.getRecentContext(conversationId, 10);

        // 添加当前用户消息到会话
        if (userId != null && conversationId != null && !conversationId.isEmpty()) {
            conversationService.addUserMessage(userId, conversationId, input);
        }

        // 执行请求（传入上下文）
        TaskResult result = agentCoordinator.execute(input, modelName, userId, referenceImages, context);

        // 添加助手回复到会话
        if (userId != null && conversationId != null && !conversationId.isEmpty() && result.isSuccess()) {
            conversationService.addAssistantMessage(userId, conversationId, result.getMessage());
        }

        System.out.println("[TRACE-CTL] /master 返回: success=" + result.isSuccess()
                + ", message前80字=" + (result.getMessage() != null
                        ? result.getMessage().substring(0, Math.min(80, result.getMessage().length()))
                        : "null"));
        return ResponseEntity.ok(result);
    }

    /**
     * 意图分析接口 - 仅分析用户输入，不执行
     */
    @PostMapping("/analyze")
    public ResponseEntity<Map<String, Object>> analyzeInput(@RequestBody Map<String, Object> request) {
        String input = (String) request.get("input");
        
        log.info("意图分析请求: input={}", input);
        
        ManjuMaster.IntentAnalysis analysis = manjuMaster.analyzeInput(input);
        
        Map<String, Object> response = new HashMap<>();
        response.put("intentType", analysis.getIntentType().name());
        response.put("theme", analysis.getTheme());
        response.put("style", analysis.getStyle());
        response.put("parameters", analysis.getParameters());
        response.put("description", analysis.getDescription());
        
        return ResponseEntity.ok(response);
    }

    @PostMapping("/execute")
    public ResponseEntity<TaskResult> executeTool(@RequestBody Map<String, Object> request) {
        String toolName = (String) request.get("toolName");
        String modelName = (String) request.get("model");
        @SuppressWarnings("unchecked")
        Map<String, Object> parameters = (Map<String, Object>) request.get("parameters");
        
        log.info("执行工具请求: toolName={}, model={}", toolName, modelName);
        
        TaskResult result = manjuAgent.executeTool(toolName, modelName, parameters);
        return ResponseEntity.ok(result);
    }

    @PostMapping("/xixi")
    public ResponseEntity<TaskResult> runXixiMode(@RequestBody Map<String, Object> request) {
        String prompt = (String) request.get("prompt");
        String style = (String) request.get("style");
        String modelName = (String) request.get("model");
        
        log.info("嘻嘻模式请求: prompt={}, style={}, model={}", prompt, style, modelName);
        
        TaskResult result = xixiAgent.runXixiMode(prompt, style, modelName);
        return ResponseEntity.ok(result);
    }

    @GetMapping("/tools")
    public ResponseEntity<Map<String, Object>> getTools() {
        Map<String, Object> response = new HashMap<>();
        response.put("tools", manjuAgent.describeTools());
        return ResponseEntity.ok(response);
    }

    @GetMapping("/models")
    public ResponseEntity<Map<String, Object>> getModels() {
        List<AiModel> models = modelFactory.getAllModels();
        
        List<Map<String, Object>> modelList = models.stream()
                .map(model -> Map.<String, Object>of(
                        "name", model.getName(),
                        "displayName", model.getDisplayName(),
                        "description", model.getDescription(),
                        "status", model.isEnabled() ? "enabled" : "disabled",
                        "capabilities", model.getCapabilities(),
                        "default", model.getName().equals(defaultModelName)
                ))
                .collect(Collectors.toList());
        
        Map<String, Object> response = new HashMap<>();
        response.put("models", modelList);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/models/{modelName}")
    public ResponseEntity<Map<String, Object>> getModelDetails(@PathVariable String modelName) {
        AiModel model = modelFactory.getModel(modelName);
        
        if (model == null) {
            return ResponseEntity.notFound().build();
        }
        
        Map<String, Object> config = new HashMap<>();
        config.put("apiUrl", modelsConfig.getJimeng().getApiUrl());
        config.put("supportedStyles", List.of("anime", "realistic", "cartoon"));
        config.put("maxResolution", "4096x4096");
        config.put("maxVideoDuration", 180);
        
        Map<String, Object> response = new HashMap<>();
        response.put("name", model.getName());
        response.put("displayName", model.getDisplayName());
        response.put("description", model.getDescription());
        response.put("status", model.isEnabled() ? "enabled" : "disabled");
        response.put("capabilities", model.getCapabilities());
        response.put("config", config);
        
        return ResponseEntity.ok(response);
    }

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> getStatus() {
        Map<String, Object> status = new HashMap<>();
        status.put("state", xixiAgent.getState().name());
        status.put("currentStep", xixiAgent.getCurrentStep());
        return ResponseEntity.ok(status);
    }

    @PostMapping("/reset")
    public ResponseEntity<Map<String, String>> reset() {
        xixiAgent.reset();
        Map<String, String> response = new HashMap<>();
        response.put("message", "代理已重置");
        return ResponseEntity.ok(response);
    }
    
    /**
     * 直接调用模型生成图片（不经过多智能体协调）
     */
    @GetMapping("/test-image-download")
    public ResponseEntity<Map<String, Object>> testImageDownload(@RequestParam String imageUrl) {
        log.info("测试图片下载: {}", imageUrl);
        
        Map<String, Object> result = new HashMap<>();
        try {
            // 模拟下载图片
            byte[] downloaded = new RestTemplate().getForObject(imageUrl, byte[].class);
            if (downloaded != null && downloaded.length > 0) {
                String b64 = Base64.getEncoder().encodeToString(downloaded);
                result.put("success", true);
                result.put("size", downloaded.length);
                result.put("base64Length", b64.length());
                result.put("base64Prefix", b64.substring(0, Math.min(50, b64.length())));
                log.info("图片下载成功: size={}, base64Length={}", downloaded.length, b64.length());
            } else {
                result.put("success", false);
                result.put("error", "下载的图片为空");
            }
        } catch (Exception e) {
            result.put("success", false);
            result.put("error", e.getMessage());
            log.error("图片下载失败", e);
        }
        
        return ResponseEntity.ok(result);
    }

    @PostMapping("/generate/image")
    public ResponseEntity<TaskResult> generateImageDirect(@RequestBody Map<String, Object> request) {
        String prompt = (String) request.get("prompt");
        String modelName = (String) request.get("modelName");
        @SuppressWarnings("unchecked")
        List<String> referenceImages = (List<String>) request.get("referenceImages");
        String style = (String) request.get("style");
        String resolution = (String) request.get("resolution");
        
        log.info("直接生成图片请求: prompt={}, model={}, referenceImages={}, style={}, resolution={}", 
                prompt, modelName, referenceImages != null ? referenceImages.size() + "张" : "无", style, resolution);
        
        if (referenceImages != null && !referenceImages.isEmpty()) {
            log.info("参考图片URL: {}", referenceImages);
        }
        
        try {
            AiModel model = modelFactory.getModel(modelName != null ? modelName : defaultModelName);
            if (model == null) {
                return ResponseEntity.badRequest().body(TaskResult.builder()
                        .success(false)
                        .message("未知模型: " + modelName)
                        .build());
            }
            
            Map<String, Object> params = new HashMap<>();
            params.put("prompt", prompt);
            if (style != null && !style.isEmpty()) {
                params.put("style", style);
            }
            params.put("resolution", resolution != null ? resolution : "1:1");
            params.put("referenceImages", referenceImages);
            
            log.info("调用模型生成，参数: {}", params);
            
            String result = model.generateImage(params);
            
            log.info("模型生成结果: {}", result);

            // 自动保存到资产库
            if (result != null && !result.isEmpty()) {
                try {
                    Long userId = SecurityUtils.getCurrentUserId();
                    materialService.saveGeneratedImageUrl(
                            userId != null ? userId : 1L, result, prompt,
                            modelName != null ? modelName : defaultModelName, style, "image");
                    log.info("图片已自动保存到资产库: url={}", result);
                } catch (Exception saveErr) {
                    log.warn("自动保存到资产库失败（不影响主流程）: {}", saveErr.getMessage());
                }
            }
            
            Map<String, Object> responseData = new HashMap<>();
            if (result != null && !result.isEmpty()) {
                responseData.put("images", List.of(result));
                responseData.put("url", result);
            }
            
            return ResponseEntity.ok(TaskResult.builder()
                    .success(result != null && !result.isEmpty())
                    .message(result != null && !result.isEmpty() ? "生成成功" : "生成失败")
                    .data(responseData)
                    .build());
        } catch (Exception e) {
            log.error("直接生成图片失败", e);
            return ResponseEntity.ok(TaskResult.builder()
                    .success(false)
                    .message("生成失败: " + e.getMessage())
                    .build());
        }
    }

    @PostMapping("/generate/video")
    public ResponseEntity<TaskResult> generateVideoDirect(@RequestBody Map<String, Object> request) {
        String prompt = (String) request.get("prompt");
        String modelName = (String) request.get("modelName");
        @SuppressWarnings("unchecked")
        List<String> referenceImages = (List<String>) request.get("referenceImages");
        String style = (String) request.get("style");
        Integer duration = (Integer) request.get("duration");
        String resolution = (String) request.get("resolution");
        
        log.info("直接生成视频请求: prompt={}, model={}, referenceImages={}, style={}, duration={}, resolution={}", 
                prompt, modelName, referenceImages != null ? referenceImages.size() + "张" : "无", style, duration, resolution);
        
        if (referenceImages != null && !referenceImages.isEmpty()) {
            log.info("参考图片URL: {}", referenceImages);
        }
        
        try {
            AiModel model = modelFactory.getModel(modelName != null ? modelName : defaultModelName);
            if (model == null) {
                return ResponseEntity.badRequest().body(TaskResult.builder()
                        .success(false)
                        .message("未知模型: " + modelName)
                        .build());
            }
            
            Map<String, Object> params = new HashMap<>();
            params.put("prompt", prompt);
            if (style != null && !style.isEmpty()) {
                params.put("style", style);
            }
            params.put("referenceImages", referenceImages);
            params.put("duration", duration != null ? duration : 5);
            params.put("resolution", resolution != null ? resolution : "720p");
            
            log.info("调用模型生成视频，参数: {}", params);
            
            String result = model.createVideo(params);
            
            log.info("视频生成结果: {}", result);

            Map<String, Object> responseData = new HashMap<>();
            if (result != null && !result.isEmpty()) {
                responseData.put("videoUrl", result);
                responseData.put("url", result);
                
                // 保存到用户资产库
                try {
                    Long userId = SecurityUtils.getCurrentUserId();
                    if (userId != null) {
                        Material savedMaterial = materialService.saveGeneratedVideoUrl(
                            userId, 
                            result, 
                            prompt, 
                            modelName != null ? modelName : defaultModelName,
                            style
                        );
                        log.info("视频已保存到资产库: materialId={}", savedMaterial.getId());
                        responseData.put("materialId", savedMaterial.getId());
                    }
                } catch (Exception e) {
                    log.warn("保存视频到资产库失败: {}", e.getMessage());
                }
            }
            
            return ResponseEntity.ok(TaskResult.builder()
                    .success(result != null && !result.isEmpty())
                    .message(result != null && !result.isEmpty() ? "视频生成成功" : "视频生成失败")
                    .data(responseData)
                    .build());
        } catch (Exception e) {
            log.error("直接生成视频失败", e);
            return ResponseEntity.ok(TaskResult.builder()
                    .success(false)
                    .message("视频生成失败: " + e.getMessage())
                    .build());
        }
    }
}