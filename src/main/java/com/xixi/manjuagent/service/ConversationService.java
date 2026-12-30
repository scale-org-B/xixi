package com.xixi.manjuagent.service;

import com.xixi.manjuagent.entity.ChatMessage;
import com.xixi.manjuagent.mapper.ChatMessageMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 会话管理服务
 * 负责管理对话历史和上下文
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConversationService {

    private final ChatMessageMapper chatMessageMapper;

    /**
     * 默认上下文长度（最近的消息数量）
     */
    private static final int DEFAULT_CONTEXT_SIZE = 10;

    /**
     * 最大上下文长度
     */
    private static final int MAX_CONTEXT_SIZE = 20;

    /**
     * 添加用户消息到会话
     */
    @Transactional
    public ChatMessage addUserMessage(Long userId, String conversationId, String content) {
        ChatMessage message = ChatMessage.builder()
                .userId(userId)
                .conversationId(conversationId)
                .role("user")
                .content(content)
                .build();
        
        chatMessageMapper.insert(message);
        log.debug("添加用户消息: userId={}, conversationId={}, messageId={}", userId, conversationId, message.getId());
        
        return message;
    }

    /**
     * 添加助手消息到会话
     */
    @Transactional
    public ChatMessage addAssistantMessage(Long userId, String conversationId, String content) {
        ChatMessage message = ChatMessage.builder()
                .userId(userId)
                .conversationId(conversationId)
                .role("assistant")
                .content(content)
                .build();
        
        chatMessageMapper.insert(message);
        log.debug("添加助手消息: userId={}, conversationId={}, messageId={}", userId, conversationId, message.getId());
        
        return message;
    }

    /**
     * 获取会话的最近上下文（用于普通模式）
     * 返回格式化后的消息列表，可以直接用于LLM的messages参数
     */
    public List<Map<String, String>> getRecentContext(String conversationId, int contextSize) {
        if (conversationId == null || conversationId.isEmpty()) {
            return new ArrayList<>();
        }

        // 限制上下文大小
        int size = Math.min(contextSize > 0 ? contextSize : DEFAULT_CONTEXT_SIZE, MAX_CONTEXT_SIZE);
        
        // 查询最近的消息（倒序，然后反转保证正序）
        List<ChatMessage> messages = chatMessageMapper.selectRecentByConversationId(conversationId, size);
        Collections.reverse(messages); // 转为正序

        // 格式化为LLM需要的格式
        return messages.stream()
                .map(msg -> {
                    Map<String, String> formatted = new HashMap<>();
                    formatted.put("role", msg.getRole());
                    formatted.put("content", msg.getContent());
                    return formatted;
                })
                .collect(Collectors.toList());
    }

    /**
     * 获取会话的完整上下文
     */
    public List<Map<String, String>> getFullContext(String conversationId) {
        if (conversationId == null || conversationId.isEmpty()) {
            return new ArrayList<>();
        }

        List<ChatMessage> messages = chatMessageMapper.selectAllByConversationId(conversationId);
        
        return messages.stream()
                .map(msg -> {
                    Map<String, String> formatted = new HashMap<>();
                    formatted.put("role", msg.getRole());
                    formatted.put("content", msg.getContent());
                    return formatted;
                })
                .collect(Collectors.toList());
    }

    /**
     * 获取上下文的文本摘要（用于RAG检索）
     * 将对话历史转换为可检索的文本
     */
    public String getContextSummary(String conversationId) {
        List<Map<String, String>> context = getRecentContext(conversationId, DEFAULT_CONTEXT_SIZE);
        
        if (context.isEmpty()) {
            return "";
        }

        StringBuilder summary = new StringBuilder();
        summary.append("【对话历史摘要】\n");
        
        for (Map<String, String> msg : context) {
            String role = msg.get("role").equals("user") ? "用户" : "助手";
            String content = msg.get("content");
            // 截断过长的内容
            if (content.length() > 200) {
                content = content.substring(0, 200) + "...";
            }
            summary.append(role).append("：").append(content).append("\n");
        }
        
        return summary.toString();
    }

    /**
     * 获取会话中所有用户输入的合并文本（用于RAG检索）
     */
    public String getUserQueryHistory(String conversationId) {
        List<ChatMessage> messages = chatMessageMapper.selectRecentByConversationId(conversationId, DEFAULT_CONTEXT_SIZE);
        
        StringBuilder history = new StringBuilder();
        for (ChatMessage msg : messages) {
            if ("user".equals(msg.getRole())) {
                history.append(msg.getContent()).append(" ");
            }
        }
        
        return history.toString().trim();
    }

    /**
     * 获取会话的关键词（用于RAG检索优化）
     * 从对话历史中提取关键词
     */
    public List<String> extractContextKeywords(String conversationId) {
        String history = getUserQueryHistory(conversationId);
        
        if (history.isEmpty()) {
            return new ArrayList<>();
        }

        // 简单的关键词提取（基于停用词过滤）
        Set<String> keywords = new HashSet<>();
        String[] words = history.split("[\\s,，。！？、；：\"'（）]+");
        
        for (String word : words) {
            // 过滤太短或太长的词
            if (word.length() >= 2 && word.length() <= 10) {
                keywords.add(word);
            }
        }
        
        return new ArrayList<>(keywords);
    }

    /**
     * 清除会话历史
     */
    @Transactional
    public void clearConversation(String conversationId) {
        chatMessageMapper.deleteByConversationId(conversationId);
        log.info("清除会话历史: conversationId={}", conversationId);
    }

    /**
     * 创建新的会话ID
     */
    public String createConversationId() {
        return "conv-" + UUID.randomUUID().toString();
    }

    /**
     * 获取会话统计信息
     */
    public Map<String, Object> getConversationStats(String conversationId) {
        Map<String, Object> stats = new HashMap<>();
        
        int count = chatMessageMapper.countByConversationId(conversationId);
        stats.put("messageCount", count);
        stats.put("conversationId", conversationId);
        
        return stats;
    }

    /**
     * 判断是否为新会话
     */
    public boolean isNewConversation(String conversationId) {
        if (conversationId == null || conversationId.isEmpty()) {
            return true;
        }
        return chatMessageMapper.countByConversationId(conversationId) == 0;
    }
}
