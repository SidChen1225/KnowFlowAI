package com.knowflow.chat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.knowflow.chat.entity.ChatSource;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface ChatSourceMapper extends BaseMapper<ChatSource> {

    @Select("""
            SELECT *
            FROM chat_source
            WHERE message_id = #{messageId}
              AND tenant_id = #{tenantId}
            ORDER BY rank_no, id
            """)
    List<ChatSource> selectByMessage(
            @Param("messageId") Long messageId,
            @Param("tenantId") Long tenantId
    );
}
