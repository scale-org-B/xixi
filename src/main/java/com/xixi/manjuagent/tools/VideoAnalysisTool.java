package com.xixi.manjuagent.tools;

import com.xixi.manjuagent.agent.ToolCallAgent.ToolInterface;
import com.xixi.manjuagent.model.JimengModel;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
@Slf4j
public class VideoAnalysisTool implements ToolInterface {

    private final JimengModel jimengModel;

    public VideoAnalysisTool(JimengModel jimengModel) {
        this.jimengModel = jimengModel;
    }

    @Override
    public String getName() {
        return "analyzeVideo";
    }

    @Override
    public String getDescription() {
        return "视频解析工具：使用即梦AI分析视频内容";
    }

    @Override
    public Object execute(Map<String, Object> parameters) {
        String videoUrl = (String) parameters.get("videoUrl");
        String question = parameters.get("question") != null ? (String) parameters.get("question") : "请描述这个视频的内容";
        
        log.info("调用视频解析工具: videoUrl={}, question={}", videoUrl, question);
        
        if (!jimengModel.isEnabled()) {
            log.warn("即梦AI未启用");
            return "视频解析服务未启用";
        }
        
        try {
            String result = jimengModel.analyzeVideo(Map.of(
                    "videoUrl", videoUrl,
                    "question", question
            ));
            log.info("视频解析完成");
            return result;
        } catch (Exception e) {
            log.error("视频解析失败: {}", e.getMessage());
            throw new RuntimeException("视频解析失败: " + e.getMessage(), e);
        }
    }
}