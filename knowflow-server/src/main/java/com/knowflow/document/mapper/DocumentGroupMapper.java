package com.knowflow.document.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.knowflow.document.entity.DocumentGroup;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface DocumentGroupMapper extends BaseMapper<DocumentGroup> {

    @Select("""
            SELECT *
            FROM document_group
            WHERE id = #{id}
              AND tenant_id = #{tenantId}
              AND deleted_at IS NULL
            """)
    DocumentGroup selectByIdAndTenant(
            @Param("id") Long id,
            @Param("tenantId") Long tenantId
    );
}
