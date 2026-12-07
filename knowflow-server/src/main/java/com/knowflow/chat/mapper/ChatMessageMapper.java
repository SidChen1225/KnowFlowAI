package com.knowflow.chat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.knowflow.chat.entity.ChatMessage;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface ChatMessageMapper extends BaseMapper<ChatMessage> {

    @Select("""
            SELECT *
            FROM chat_message
            WHERE conversation_id = #{conversationId}
              AND tenant_id = #{tenantId}
            ORDER BY created_at, id
            """)
    List<ChatMessage> selectByConversation(
            @Param("conversationId") Long conversationId,
            @Param("tenantId") Long tenantId
    );

    @Select("""
            SELECT count(*)
            FROM chat_message
            WHERE conversation_id = #{conversationId}
              AND tenant_id = #{tenantId}
            """)
    long countByConversation(
            @Param("conversationId") Long conversationId,
            @Param("tenantId") Long tenantId
    );

    @Delete("""
            DELETE FROM chat_message
            WHERE conversation_id = #{conversationId}
              AND tenant_id = #{tenantId}
            """)
    int deleteByConversation(
            @Param("conversationId") Long conversationId,
            @Param("tenantId") Long tenantId
    );
}
