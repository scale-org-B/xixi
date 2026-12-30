package com.xixi.manjuagent.config;

import com.xixi.manjuagent.service.RagService;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Configuration;

/**
 * RAG配置类 - 在应用启动时初始化知识库
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class RagConfig {

    private final RagService ragService;

    /**
     * 应用启动时初始化RAG知识库
     */
    @PostConstruct
    public void initRagKnowledgeBase() {
        log.info("初始化RAG知识库...");
        ragService.initializeKnowledgeBase();
    }
}