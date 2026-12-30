package com.xixi.manjuagent.service;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * RAG服务 - 检索增强生成
 * 为嘻嘻模式提供知识库检索和上下文增强功能
 */
@Slf4j
@Service
public class RagService {

    @Value("${rag.enabled:true}")
    private boolean ragEnabled;

    @Value("${rag.embedding-api-url:https://api.deepseek.com/v1/embeddings}")
    private String embeddingApiUrl;

    @Value("${rag.deepseek-api-key:}")
    private String deepseekApiKey;

    @Value("${rag.knowledge-folder:knowledge}")
    private String knowledgeFolder;

    @Value("${rag.chunk-size:500}")
    private int chunkSize;

    @Value("${rag.chunk-overlap:50}")
    private int chunkOverlap;

    @Value("${rag.load-from-folder:true}")
    private boolean loadFromFolder;

    private final RestTemplate restTemplate = new RestTemplate();

    // 内存向量存储（演示用，生产环境应使用专业向量数据库）
    private final Map<String, KnowledgeEntry> knowledgeBase = new ConcurrentHashMap<>();
    private final Map<String, double[]> embeddingCache = new ConcurrentHashMap<>();

    /**
     * 知识条目
     */
    @Data
    public static class KnowledgeEntry {
        private String id;
        private String title;
        private String content;
        private String category;
        private double[] embedding;
        private long createdAt;
    }

    /**
     * 检索结果
     */
    @Data
    public static class RetrievalResult {
        private String id;
        private String title;
        private String content;
        private String category;
        private double similarity;
    }

    /**
     * 增强后的提示词
     */
    @Data
    public static class EnhancedPrompt {
        private String originalPrompt;
        private String enhancedPrompt;
        private List<RetrievalResult> referencedKnowledge;
        private int referenceCount;
    }

    /**
     * 初始化知识库
     */
    public void initializeKnowledgeBase() {
        if (!ragEnabled) {
            log.info("RAG功能未启用");
            return;
        }
        
        // 预加载漫剧创作相关的知识
        loadDefaultKnowledge();
        
        // 从文件夹加载文档并切割
        if (loadFromFolder) {
            loadDocumentsFromFolder();
        }
        
        log.info("RAG知识库初始化完成，共 {} 条知识", knowledgeBase.size());
    }

    /**
     * 从文件夹加载文档并切割
     */
    private void loadDocumentsFromFolder() {
        try {
            Path folderPath = Paths.get(knowledgeFolder);
            boolean loaded = false;
            
            // 首先尝试从文件系统加载
            if (Files.exists(folderPath) && Files.isDirectory(folderPath)) {
                log.info("开始从文件系统加载文档: {}", folderPath);
                loadDocumentsFromPath(folderPath);
                loaded = true;
            }
            
            // 如果文件系统不存在，尝试从classpath资源加载
            if (!loaded) {
                loaded = loadDocumentsFromClasspath();
            }
            
            if (!loaded) {
                log.info("知识文件夹不存在或为空，跳过文档加载: {}", knowledgeFolder);
            }
            
        } catch (Exception e) {
            log.error("加载文档失败: {}", e.getMessage(), e);
        }
    }

    /**
     * 从classpath加载文档（支持jar包内的资源）
     */
    private boolean loadDocumentsFromClasspath() {
        try {
            // 尝试获取classpath下的资源URL列表
            String classPath = System.getProperty("java.class.path");
            if (classPath != null && classPath.contains(".jar")) {
                // 运行在jar环境中
                return loadDocumentsFromJar();
            } else {
                // 运行在文件系统环境中
                ClassPathResource resource = new ClassPathResource(knowledgeFolder);
                if (resource.exists()) {
                    File folder = resource.getFile();
                    if (folder.isDirectory()) {
                        log.info("从classpath文件系统加载: {}", knowledgeFolder);
                        File[] files = folder.listFiles();
                        if (files != null) {
                            for (File file : files) {
                                if (file.isFile() && isSupportedFile(file.getName())) {
                                    loadDocumentFile(file.toPath());
                                }
                            }
                            return true;
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.warn("从classpath加载失败: {}", e.getMessage());
        }
        return false;
    }

    /**
     * 从jar包中加载文档
     */
    private boolean loadDocumentsFromJar() {
        try {
            // 使用资源扫描器查找classpath中的文档
            String[] supportedExtensions = {".md", ".txt", ".markdown", ".text"};
            java.net.URL dirURL = getClass().getClassLoader().getResource(knowledgeFolder);
            
            if (dirURL != null) {
                String protocol = dirURL.getProtocol();
                if ("jar".equals(protocol)) {
                    // 从jar包中读取
                    log.info("从jar包内加载知识文档: {}", knowledgeFolder);
                    return loadDocumentsFromJarStream();
                }
            }
        } catch (Exception e) {
            log.debug("从jar加载失败: {}", e.getMessage());
        }
        return false;
    }

    /**
     * 使用流式读取从jar包加载文档
     */
    private boolean loadDocumentsFromJarStream() {
        try {
            // 尝试不同的资源路径
            String[] resourcePaths = {
                knowledgeFolder + "/anime-style-guide.md",
                knowledgeFolder + "/composition-guide.md",
                knowledgeFolder + "/character-design.md"
            };
            
            int loadedCount = 0;
            for (String resourcePath : resourcePaths) {
                try {
                    ClassPathResource resource = new ClassPathResource(resourcePath);
                    if (resource.exists()) {
                        String content = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                        String fileName = resourcePath.substring(resourcePath.lastIndexOf('/') + 1);
                        
                        log.info("加载文档: {} (大小: {} 字符)", fileName, content.length());
                        
                        List<String> paragraphs = splitByParagraphs(content);
                        List<String> chunks = mergeIntoChunks(paragraphs);
                        
                        String docId = "doc-" + fileName.replaceAll("[^a-zA-Z0-9.-]", "-");
                        int chunkIndex = 0;
                        for (String chunk : chunks) {
                            String chunkId = docId + "-" + chunkIndex;
                            String title = extractTitle(chunk, fileName, chunkIndex);
                            addKnowledge(chunkId, title, chunk.trim(), "document");
                            chunkIndex++;
                        }
                        
                        log.info("文档 {} 切割成 {} 个知识块", fileName, chunks.size());
                        loadedCount++;
                    }
                } catch (Exception e) {
                    log.debug("加载资源失败 {}: {}", resourcePath, e.getMessage());
                }
            }
            
            if (loadedCount > 0) {
                log.info("成功从jar包加载 {} 个文档", loadedCount);
                return true;
            }
        } catch (Exception e) {
            log.error("从jar流加载失败: {}", e.getMessage());
        }
        return false;
    }

    /**
     * 检查文件扩展名是否支持
     */
    private boolean isSupportedFile(String fileName) {
        String lowerName = fileName.toLowerCase();
        return lowerName.endsWith(".txt") || 
               lowerName.endsWith(".md") || 
               lowerName.endsWith(".markdown") || 
               lowerName.endsWith(".text");
    }

    /**
     * 从指定路径加载文档
     */
    private void loadDocumentsFromPath(Path folderPath) {
        try (Stream<Path> files = Files.walk(folderPath, 1)) {
            files.filter(Files::isRegularFile)
                 .filter(path -> isSupportedFile(path.getFileName().toString()))
                 .forEach(this::loadDocumentFile);
        } catch (Exception e) {
            log.error("从路径加载文档失败 {}: {}", folderPath, e.getMessage());
        }
    }

    /**
     * 加载并切割单个文档
     */
    private void loadDocumentFile(Path filePath) {
        try {
            String content = Files.readString(filePath, StandardCharsets.UTF_8);
            String fileName = filePath.getFileName().toString();
            String docId = "doc-" + fileName.replaceAll("[^a-zA-Z0-9.-]", "-");
            
            log.info("处理文档: {} (大小: {} 字符)", fileName, content.length());
            
            // 按段落分割
            List<String> paragraphs = splitByParagraphs(content);
            
            // 合并成块
            List<String> chunks = mergeIntoChunks(paragraphs);
            
            // 添加每个块到知识库
            int chunkIndex = 0;
            for (String chunk : chunks) {
                String chunkId = docId + "-" + chunkIndex;
                String title = extractTitle(chunk, fileName, chunkIndex);
                
                addKnowledge(chunkId, title, chunk.trim(), "document");
                chunkIndex++;
            }
            
            log.info("文档 {} 切割成 {} 个知识块", fileName, chunks.size());
            
        } catch (Exception e) {
            log.error("处理文档失败 {}: {}", filePath, e.getMessage());
        }
    }

    /**
     * 按段落分割文本
     */
    private List<String> splitByParagraphs(String text) {
        List<String> paragraphs = new ArrayList<>();
        
        // 先按双换行分割
        String[] parts = text.split("\\n\\s*\\n");
        
        for (String part : parts) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) continue;
            
            // 如果段落太长，按单换行再分割
            if (trimmed.length() > chunkSize * 2) {
                String[] lines = trimmed.split("\\n");
                StringBuilder current = new StringBuilder();
                
                for (String line : lines) {
                    if (line.trim().isEmpty()) {
                        if (current.length() > 0) {
                            String paragraph = current.toString().trim();
                            if (!paragraph.isEmpty()) {
                                paragraphs.add(paragraph);
                            }
                            current = new StringBuilder();
                        }
                    } else {
                        current.append(line.trim()).append(" ");
                    }
                }
                
                if (current.length() > 0) {
                    String lastParagraph = current.toString().trim();
                    if (!lastParagraph.isEmpty()) {
                        paragraphs.add(lastParagraph);
                    }
                }
            } else {
                paragraphs.add(trimmed);
            }
        }
        
        return paragraphs;
    }

    /**
     * 将段落合并成指定大小的块
     */
    private List<String> mergeIntoChunks(List<String> paragraphs) {
        List<String> chunks = new ArrayList<>();
        StringBuilder currentChunk = new StringBuilder();
        
        for (String paragraph : paragraphs) {
            // 如果单个段落超过chunkSize，需要进一步分割
            if (paragraph.length() > chunkSize) {
                // 先保存当前块
                if (currentChunk.length() > 0) {
                    chunks.add(currentChunk.toString());
                    currentChunk = new StringBuilder();
                }
                
                // 分割长段落
                chunks.addAll(splitLongParagraph(paragraph));
            } else if (currentChunk.length() + paragraph.length() + 1 <= chunkSize) {
                // 可以加入当前块
                if (currentChunk.length() > 0) {
                    currentChunk.append("\n\n");
                }
                currentChunk.append(paragraph);
            } else {
                // 保存当前块，开始新块
                if (currentChunk.length() > 0) {
                    chunks.add(currentChunk.toString());
                }
                currentChunk = new StringBuilder(paragraph);
            }
        }
        
        // 添加最后一个块
        if (currentChunk.length() > 0) {
            chunks.add(currentChunk.toString());
        }
        
        return chunks;
    }

    /**
     * 分割过长的段落
     */
    private List<String> splitLongParagraph(String text) {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        
        // 按句子分割
        String[] sentences = text.split("(?<=[。！？.!?])\\s*");
        
        for (String sentence : sentences) {
            if (sentence.trim().isEmpty()) continue;
            
            if (current.length() + sentence.length() + 1 <= chunkSize) {
                if (current.length() > 0) {
                    current.append(" ");
                }
                current.append(sentence.trim());
            } else {
                if (current.length() > 0) {
                    result.add(current.toString());
                }
                current = new StringBuilder(sentence.trim());
            }
        }
        
        if (current.length() > 0) {
            result.add(current.toString());
        }
        
        return result;
    }

    /**
     * 从文本块中提取标题
     */
    private String extractTitle(String chunk, String fileName, int index) {
        // 尝试找到第一个标题
        String[] lines = chunk.split("\\n");
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("#")) {
                return trimmed.replaceAll("^#+\\s*", "");
            }
            if (trimmed.length() > 0 && trimmed.length() < 50) {
                return trimmed;
            }
        }
        
        // 如果没找到，使用文件名和序号
        String baseName = fileName.replaceAll("\\.(txt|md|markdown|text)$", "");
        return baseName + " (第" + (index + 1) + "部分)";
    }

    /**
     * 加载默认知识库
     */
    private void loadDefaultKnowledge() {
        addKnowledge("style-guide-anime", "动漫风格指南", 
            "动漫风格特点：\n" +
            "- 人物：大眼睛、彩色头发、简化的鼻子和嘴巴\n" +
            "- 场景：鲜艳的色彩、夸张的表情\n" +
            "- 光影：柔和的阴影、高光强调\n" +
            "- 比例：头身比通常为6-8头身\n" +
            "- 常见风格：日系动漫、美漫、Q版",
            "style");

        addKnowledge("scene-composition", "场景构图技巧",
            "漫画场景构图规则：\n" +
            "- 三分构图法：将画面分为三等分，主体放在交叉点\n" +
            "- 引导线：利用线条引导观众视线\n" +
            "- 对称构图：营造稳定感\n" +
            "- 对角线构图：增加动感\n" +
            "- 留白：适当留白让画面呼吸",
            "composition");

        addKnowledge("character-design", "角色设计原则",
            "动漫角色设计要点：\n" +
            "- 独特的发型和发色\n" +
            "- 标志性服装\n" +
            "- 个性化配饰\n" +
            "- 夸张的表情和动作\n" +
            "- 符合角色性格的配色方案\n" +
            "- 剪影识别度高",
            "character");

        addKnowledge("storytelling", "叙事技巧",
            "漫画叙事技巧：\n" +
            "- 分镜节奏：快慢结合\n" +
            "- 镜头切换：远景、中景、近景交替\n" +
            "- 对话精简：每句台词都要有目的\n" +
            "- 留白艺术：让读者想象\n" +
            "- 情绪递进：逐步建立高潮",
            "story");

        addKnowledge("color-theory", "色彩理论",
            "漫画配色指南：\n" +
            "- 互补色：红配绿、蓝配橙、黄配紫\n" +
            "- 类似色：相邻色系营造和谐\n" +
            "- 色调统一：保持整体色调一致\n" +
            "- 对比强调：用对比突出重点\n" +
            "- 情感色彩：暖色热情、冷色冷静",
            "color");

        addKnowledge("school-theme", "校园题材指南",
            "校园题材漫剧要点：\n" +
            "- 场景：教室、操场、图书馆、屋顶\n" +
            "- 角色：学生、老师、社团成员\n" +
            "- 常见剧情：友情、爱情、成长、梦想\n" +
            "- 季节元素：樱花（春天）、紫阳花（夏天）、红叶（秋天）、雪景（冬天）\n" +
            "- 校服设计：体现学校特色",
            "theme_school");

        addKnowledge("fantasy-theme", "奇幻题材指南",
            "奇幻题材漫剧要点：\n" +
            "- 世界观设定：魔法系统、种族、历史\n" +
            "- 魔法元素：火焰、冰霜、雷电、光明、黑暗\n" +
            "- 角色职业：战士、法师、刺客、牧师\n" +
            "- 场景：魔法森林、城堡、地下城、天空之城\n" +
            "- 怪物设计：龙、精灵、兽人、魔物",
            "theme_fantasy");

        addKnowledge("action-scene", "动作场景绘制",
            "动作场景绘制要点：\n" +
            "- 动态线条：表现速度和力量\n" +
            "- 夸张透视：增强视觉冲击力\n" +
            "- 速度线：表现运动轨迹\n" +
            "- 张力表现：肌肉紧绷、衣纹飘动\n" +
            "- 光影对比：突出主体",
            "action");

        addKnowledge("emotion-expression", "情感表达",
            "角色情感表达技巧：\n" +
            "- 眼神：传达内心情绪\n" +
            "- 微表情：细微的面部变化\n" +
            "- 肢体语言：姿势和动作\n" +
            "- 色彩烘托：背景色表达情绪\n" +
            "- 对话框：字体和位置",
            "emotion");

        addKnowledge("background-art", "背景绘制",
            "背景绘制要点：\n" +
            "- 透视准确：一点、两点、三点透视\n" +
            "- 细节丰富：增加场景真实感\n" +
            "- 层次分明：前景、中景、背景\n" +
            "- 氛围营造：光线、天气、季节\n" +
            "- 风格统一：与角色风格匹配",
            "background");
    }

    /**
     * 添加知识到知识库
     */
    public void addKnowledge(String id, String title, String content, String category) {
        if (!ragEnabled) return;
        
        KnowledgeEntry entry = new KnowledgeEntry();
        entry.setId(id);
        entry.setTitle(title);
        entry.setContent(content);
        entry.setCategory(category);
        entry.setCreatedAt(System.currentTimeMillis());
        
        // 生成嵌入向量
        try {
            double[] embedding = generateEmbedding(content);
            entry.setEmbedding(embedding);
            embeddingCache.put(id, embedding);
        } catch (Exception e) {
            log.warn("生成嵌入向量失败，使用随机向量: {}", e.getMessage());
            entry.setEmbedding(generateRandomEmbedding());
        }
        
        knowledgeBase.put(id, entry);
        log.debug("添加知识: {} - {}", id, title);
    }

    /**
     * 根据查询检索相关知识（支持上下文感知）
     */
    public List<RetrievalResult> retrieve(String query, int topK) {
        return retrieve(query, topK, null);
    }

    /**
     * 根据查询检索相关知识（支持上下文感知）
     * @param query 查询文本
     * @param topK 返回数量
     * @param context 上下文信息（用于增强检索准确性）
     */
    public List<RetrievalResult> retrieve(String query, int topK, String context) {
        if (!ragEnabled || knowledgeBase.isEmpty()) {
            return Collections.emptyList();
        }

        try {
            // 生成查询的嵌入向量
            double[] queryEmbedding = generateEmbedding(query);
            
            // 计算相似度并排序
            List<Map.Entry<String, KnowledgeEntry>> entries = new ArrayList<>(knowledgeBase.entrySet());
            entries.sort((a, b) -> {
                double simA = cosineSimilarity(queryEmbedding, a.getValue().getEmbedding());
                double simB = cosineSimilarity(queryEmbedding, b.getValue().getEmbedding());
                return Double.compare(simB, simA);
            });

            // ========== 阶段1: 初步筛选（取更多候选）==========
            List<RetrievalResult> preliminaryResults = new ArrayList<>();
            int candidateCount = Math.min(topK * 2, entries.size()); // 取2倍数量作为候选
            for (int i = 0; i < candidateCount; i++) {
                Map.Entry<String, KnowledgeEntry> entry = entries.get(i);
                double similarity = cosineSimilarity(queryEmbedding, entry.getValue().getEmbedding());
                
                // 降低初步阈值，保留更多候选
                if (similarity > 0.25) {
                    RetrievalResult result = new RetrievalResult();
                    result.setId(entry.getKey());
                    result.setTitle(entry.getValue().getTitle());
                    result.setContent(entry.getValue().getContent());
                    result.setCategory(entry.getValue().getCategory());
                    result.setSimilarity(similarity);
                    preliminaryResults.add(result);
                }
            }

            // ========== 阶段2: 最后的重新筛选机制 ==========
            List<RetrievalResult> finalResults = applyFinalFilter(preliminaryResults, query, context);
            
            // 取最终的topK结果
            if (finalResults.size() > topK) {
                finalResults = finalResults.subList(0, topK);
            }

            log.debug("RAG检索完成: 查询='{}', 初步筛选 {} 条, 最终筛选 {} 条", 
                query, preliminaryResults.size(), finalResults.size());
            return finalResults;
            
        } catch (Exception e) {
            log.error("RAG检索失败: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * 最后的重新筛选机制
     * 基于内容语义和关键词进行最终过滤
     */
    private List<RetrievalResult> applyFinalFilter(List<RetrievalResult> candidates, String query, String context) {
        List<RetrievalResult> filtered = new ArrayList<>();
        
        for (RetrievalResult candidate : candidates) {
            boolean shouldKeep = true;
            String lowerContent = candidate.getContent().toLowerCase();
            String lowerQuery = query.toLowerCase();
            
            // ========== 规则1: 内容长度过滤（太短的可能质量低）==========
            if (candidate.getContent().length() < 30) {
                shouldKeep = false;
            }
            
            // ========== 规则2: 关键词匹配检查 ==========
            if (shouldKeep) {
                String[] queryWords = lowerQuery.split("[\\s,，。！？、；：\"''（）]+");
                int matchedKeywords = 0;
                for (String word : queryWords) {
                    // 只检查2个字符以上的关键词
                    if (word.length() >= 2 && lowerContent.contains(word)) {
                        matchedKeywords++;
                    }
                }
                
                // 如果查询中有多个关键词，至少要匹配一个
                if (queryWords.length > 1 && matchedKeywords == 0) {
                    shouldKeep = false;
                }
            }
            
            // ========== 规则3: 上下文相关性检查 ==========
            if (shouldKeep && context != null && !context.isEmpty()) {
                String lowerContext = context.toLowerCase();
                
                // 检查候选内容是否与上下文相关
                // 提取上下文的关键词
                String[] contextWords = lowerContext.split("[\\s,，。！？、；：\"''（）]+");
                int contextMatches = 0;
                for (String word : contextWords) {
                    if (word.length() >= 2 && lowerContent.contains(word)) {
                        contextMatches++;
                    }
                }
                
                // 如果上下文有多个关键词，至少匹配一个
                if (contextWords.length > 3 && contextMatches == 0) {
                    // 降低权重但不直接排除
                    candidate.setSimilarity(candidate.getSimilarity() * 0.8);
                }
            }
            
            // ========== 规则4: 避免重复内容 ==========
            if (shouldKeep) {
                boolean isDuplicate = filtered.stream()
                    .anyMatch(r -> r.getContent().equals(candidate.getContent()));
                if (isDuplicate) {
                    shouldKeep = false;
                }
            }
            
            // ========== 规则5: 主题相关性评估 ==========
            if (shouldKeep) {
                double topicRelevance = calculateTopicRelevance(candidate, query);
                // 如果主题相关性太低，降低权重
                if (topicRelevance < 0.3) {
                    candidate.setSimilarity(candidate.getSimilarity() * topicRelevance);
                }
            }
            
            if (shouldKeep) {
                filtered.add(candidate);
            }
        }
        
        // 按最终相似度排序
        filtered.sort((a, b) -> Double.compare(b.getSimilarity(), a.getSimilarity()));
        
        return filtered;
    }

    /**
     * 计算主题相关性
     */
    private double calculateTopicRelevance(RetrievalResult candidate, String query) {
        String content = candidate.getContent().toLowerCase();
        String queryLower = query.toLowerCase();
        
        // 漫剧创作相关的关键词权重
        String[] creativeKeywords = {"漫剧", "漫画", "动漫", "角色", "场景", "分镜", "脚本", 
                                     "视频", "图片", "生成", "创作", "故事", "人物"};
        int creativeMatches = 0;
        for (String keyword : creativeKeywords) {
            if (queryLower.contains(keyword) && content.contains(keyword)) {
                creativeMatches++;
            }
        }
        
        // 如果查询涉及创作领域，优先匹配创作相关内容
        if (creativeMatches > 0) {
            return 0.5 + (creativeMatches * 0.1);
        }
        
        return 0.5; // 默认相关性
    }

    /**
     * 使用RAG增强提示词（支持上下文）
     */
    public EnhancedPrompt enhancePrompt(String originalPrompt) {
        return enhancePrompt(originalPrompt, null);
    }

    /**
     * 使用RAG增强提示词（支持上下文感知）
     * @param originalPrompt 原始提示词
     * @param context 上下文信息
     */
    public EnhancedPrompt enhancePrompt(String originalPrompt, String context) {
        EnhancedPrompt result = new EnhancedPrompt();
        result.setOriginalPrompt(originalPrompt);
        result.setReferenceCount(0);
        result.setReferencedKnowledge(new ArrayList<>());

        if (!ragEnabled || knowledgeBase.isEmpty()) {
            result.setEnhancedPrompt(originalPrompt);
            return result;
        }

        // 检索相关知识（传入上下文以增强检索）
        List<RetrievalResult> retrieved = retrieve(originalPrompt, 3, context);
        
        if (retrieved.isEmpty()) {
            result.setEnhancedPrompt(originalPrompt);
            return result;
        }

        // 构建增强后的提示词
        StringBuilder enhanced = new StringBuilder();
        enhanced.append("参考以下知识进行创作：\n\n");
        
        for (RetrievalResult knowledge : retrieved) {
            enhanced.append("【").append(knowledge.getTitle()).append("】\n");
            enhanced.append(knowledge.getContent()).append("\n\n");
        }
        
        enhanced.append("根据以上知识，请完成以下创作需求：\n");
        enhanced.append(originalPrompt);

        result.setEnhancedPrompt(enhanced.toString());
        result.setReferencedKnowledge(retrieved);
        result.setReferenceCount(retrieved.size());

        log.info("RAG提示词增强完成，引用了 {} 条知识", retrieved.size());
        return result;
    }

    /**
     * 生成文本嵌入向量
     */
    private double[] generateEmbedding(String text) throws Exception {
        // 如果有缓存，直接返回
        String cacheKey = Integer.toString(text.hashCode());
        if (embeddingCache.containsKey(cacheKey)) {
            return embeddingCache.get(cacheKey);
        }

        // 检查是否使用本地 Embedding 服务
        if (embeddingApiUrl != null && embeddingApiUrl.contains("embedding") && !embeddingApiUrl.contains("deepseek")) {
            // 使用本地 Embedding 服务
            return callLocalEmbeddingService(text);
        }

        if (deepseekApiKey == null || deepseekApiKey.isEmpty()) {
            // 如果没有配置API key，使用简单的哈希向量化
            return generateSimpleEmbedding(text);
        }

        // 调用DeepSeek Embedding API
        Map<String, Object> request = new HashMap<>();
        request.put("input", text);
        request.put("model", "text-embedding-3-small");

        HttpHeaders headers = new HttpHeaders();
        headers.set("Authorization", "Bearer " + deepseekApiKey);
        headers.set("Content-Type", "application/json");

        try {
            HttpEntity<Map<String, Object>> entity = new HttpEntity<>(request, headers);
            ResponseEntity<Map> response = restTemplate.postForEntity(
                embeddingApiUrl, 
                entity, 
                Map.class
            );

            if (response.getBody() != null) {
                List<Map> data = (List<Map>) response.getBody().get("data");
                if (data != null && !data.isEmpty()) {
                    List<Number> embeddingList = (List<Number>) data.get(0).get("embedding");
                    double[] embedding = embeddingList.stream()
                        .mapToDouble(Number::doubleValue)
                        .toArray();
                    embeddingCache.put(cacheKey, embedding);
                    return embedding;
                }
            }
        } catch (Exception e) {
            log.warn("调用DeepSeek Embedding API失败，使用简单向量化: {}", e.getMessage());
        }

        return generateSimpleEmbedding(text);
    }

    /**
     * 调用本地 Embedding 服务（带重试机制）
     */
    private double[] callLocalEmbeddingService(String text) {
        int maxRetries = 3;
        long retryDelayMs = 2000;
        
        for (int attempt = 1; attempt <= maxRetries; attempt++) {
            try {
                Map<String, Object> request = new HashMap<>();
                request.put("inputs", Collections.singletonList(text));

                HttpHeaders headers = new HttpHeaders();
                headers.set("Content-Type", "application/json");

                HttpEntity<Map<String, Object>> entity = new HttpEntity<>(request, headers);
                ResponseEntity<Map> response = restTemplate.postForEntity(
                    embeddingApiUrl, 
                    entity, 
                    Map.class
                );

                if (response.getBody() != null) {
                    List<List<Number>> embeddings = (List<List<Number>>) response.getBody().get("embeddings");
                    if (embeddings != null && !embeddings.isEmpty()) {
                        double[] embedding = embeddings.get(0).stream()
                            .mapToDouble(Number::doubleValue)
                            .toArray();
                        embeddingCache.put(Integer.toString(text.hashCode()), embedding);
                        return embedding;
                    }
                }
            } catch (Exception e) {
                if (attempt < maxRetries) {
                    log.warn("调用本地Embedding服务失败(第{}次尝试)，{}ms后重试: {}", attempt, retryDelayMs, e.getMessage());
                    try {
                        Thread.sleep(retryDelayMs);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                } else {
                    log.warn("调用本地Embedding服务失败(已重试{}次)，使用简单向量化: {}", maxRetries, e.getMessage());
                }
            }
        }
        return generateSimpleEmbedding(text);
    }

    /**
     * 简单的文本向量化（备用方案）
     */
    private double[] generateSimpleEmbedding(String text) {
        // 使用简单的字符频率哈希生成固定长度的向量
        int dimension = 384;
        double[] embedding = new double[dimension];
        
        String lowerText = text.toLowerCase();
        int prime = 31;
        
        for (int i = 0; i < lowerText.length(); i++) {
            char c = lowerText.charAt(i);
            int hash = (c * prime + i) % dimension;
            embedding[hash] += (c / 255.0) * (1.0 / (i + 1));
        }
        
        // 归一化
        double norm = 0;
        for (double v : embedding) {
            norm += v * v;
        }
        norm = Math.sqrt(norm);
        if (norm > 0) {
            for (int i = 0; i < embedding.length; i++) {
                embedding[i] /= norm;
            }
        }
        
        return embedding;
    }

    /**
     * 生成随机嵌入向量（用于演示）
     */
    private double[] generateRandomEmbedding() {
        double[] embedding = new double[384];
        Random random = new Random();
        double norm = 0;
        for (int i = 0; i < embedding.length; i++) {
            embedding[i] = random.nextGaussian();
            norm += embedding[i] * embedding[i];
        }
        norm = Math.sqrt(norm);
        for (int i = 0; i < embedding.length; i++) {
            embedding[i] /= norm;
        }
        return embedding;
    }

    /**
     * 计算余弦相似度
     */
    private double cosineSimilarity(double[] a, double[] b) {
        if (a.length != b.length) return 0;
        
        double dot = 0;
        double normA = 0;
        double normB = 0;
        
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        
        if (normA == 0 || normB == 0) return 0;
        
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    /**
     * 获取知识库统计信息
     */
    public Map<String, Object> getStats() {
        Map<String, Object> stats = new HashMap<>();
        stats.put("enabled", ragEnabled);
        stats.put("knowledgeCount", knowledgeBase.size());
        stats.put("cacheSize", embeddingCache.size());
        return stats;
    }

    /**
     * 清除知识库
     */
    public void clearKnowledgeBase() {
        knowledgeBase.clear();
        embeddingCache.clear();
        log.info("知识库已清空");
    }
}