package com.xixi.manjuagent.tools;

import com.xixi.manjuagent.agent.ToolCallAgent.ToolInterface;
import com.xixi.manjuagent.model.JimengModel;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
@Slf4j
public class ImageAnalysisTool implements ToolInterface {

    private final JimengModel jimengModel;

    public ImageAnalysisTool(JimengModel jimengModel) {
        this.jimengModel = jimengModel;
    }

    @Override
    public String getName() {
        return "analyzeImage";
    }

    @Override
    public String getDescription() {
        return "图片解析工具：使用即梦AI分析图片内容，支持视觉问答";
    }

    @Override
    public Object execute(Map<String, Object> parameters) {
        String imageUrl = (String) parameters.get("imageUrl");
        String question = parameters.get("question") != null ? (String) parameters.get("question") : "请描述这张图片的内容";
        
        log.info("调用图片解析工具: imageUrl={}, question={}", imageUrl, question);
        
        if (!jimengModel.isEnabled()) {
            log.warn("即梦AI未启用");
            return "图片解析服务未启用";
        }
        
        try {
            String result = jimengModel.analyzeImage(Map.of(
                    "imageUrl", imageUrl,
                    "question", question
            ));
            log.info("图片解析完成");
            return result;
        } catch (Exception e) {
            log.error("图片解析失败: {}", e.getMessage());
            throw new RuntimeException("图片解析失败: " + e.getMessage(), e);
        }
    }
}