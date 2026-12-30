package com.xixi.manjuagent.mapper;

import com.xixi.manjuagent.entity.ChatMessage;
import org.apache.ibatis.annotations.*;

import java.util.List;

/**
 * 聊天消息Mapper
 * 用于访问chat_messages表
 */
@Mapper
public interface ChatMessageMapper {

    /**
     * 插入聊天消息
     */
    @Insert("INSERT INTO chat_messages (user_id, conversation_id, role, content, created_at) " +
            "VALUES (#{userId}, #{conversationId}, #{role}, #{content}, NOW())")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(ChatMessage message);

    /**
     * 根据会话ID查询消息列表（按时间正序）
     */
    @Select("SELECT * FROM chat_messages WHERE conversation_id = #{conversationId} ORDER BY created_at ASC")
    List<ChatMessage> selectByConversationId(String conversationId);

    /**
     * 根据会话ID查询最近的消息（倒序）
     */
    @Select("SELECT * FROM chat_messages WHERE conversation_id = #{conversationId} ORDER BY created_at DESC LIMIT #{limit}")
    List<ChatMessage> selectRecentByConversationId(@Param("conversationId") String conversationId, @Param("limit") int limit);

    /**
     * 根据会话ID和用户ID查询消息
     */
    @Select("SELECT * FROM chat_messages WHERE conversation_id = #{conversationId} AND user_id = #{userId} ORDER BY created_at ASC")
    List<ChatMessage> selectByConversationIdAndUserId(@Param("conversationId") String conversationId, @Param("userId") Long userId);

    /**
     * 获取会话中的所有对话（格式化后用于上下文注入）
     */
    @Select("SELECT * FROM chat_messages WHERE conversation_id = #{conversationId} ORDER BY created_at ASC")
    List<ChatMessage> selectAllByConversationId(String conversationId);

    /**
     * 删除会话的所有消息
     */
    @Delete("DELETE FROM chat_messages WHERE conversation_id = #{conversationId}")
    int deleteByConversationId(String conversationId);

    /**
     * 删除用户的所有会话消息
     */
    @Delete("DELETE FROM chat_messages WHERE user_id = #{userId}")
    int deleteByUserId(Long userId);

    /**
     * 查询用户最近的会话列表
     */
    @Select("SELECT DISTINCT conversation_id FROM chat_messages WHERE user_id = #{userId} ORDER BY created_at DESC LIMIT #{limit}")
    List<String> selectRecentConversationIds(@Param("userId") Long userId, @Param("limit") int limit);

    /**
     * 获取会话消息数量
     */
    @Select("SELECT COUNT(*) FROM chat_messages WHERE conversation_id = #{conversationId}")
    int countByConversationId(String conversationId);
}
