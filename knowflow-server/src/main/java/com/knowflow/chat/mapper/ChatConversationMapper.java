package com.knowflow.chat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.knowflow.chat.entity.ChatConversation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface ChatConversationMapper extends BaseMapper<ChatConversation> {

    @Select("""
            SELECT *
            FROM chat_conversation
            WHERE id = #{id}
              AND tenant_id = #{tenantId}
              AND user_id = #{userId}
            """)
    ChatConversation selectOwned(
            @Param("id") Long id,
            @Param("tenantId") Long tenantId,
            @Param("userId") Long userId
    );

    @Select("""
            SELECT *
            FROM chat_conversation
            WHERE tenant_id = #{tenantId}
              AND user_id = #{userId}
              AND status = 'ACTIVE'
            ORDER BY updated_at DESC, id DESC
            """)
    List<ChatConversation> selectByOwner(
            @Param("tenantId") Long tenantId,
            @Param("userId") Long userId
    );
}
