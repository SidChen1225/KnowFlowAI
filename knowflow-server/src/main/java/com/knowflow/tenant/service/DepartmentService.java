package com.knowflow.tenant.service;

import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.tenant.context.TenantContext;
import com.knowflow.tenant.context.TenantContextHolder;
import com.knowflow.tenant.dto.CreateDepartmentRequest;
import com.knowflow.tenant.entity.SysDepartment;
import com.knowflow.tenant.entity.SysTenant;
import com.knowflow.tenant.entity.SysTenantMember;
import com.knowflow.tenant.enums.DepartmentStatus;
import com.knowflow.tenant.enums.MemberStatus;
import com.knowflow.tenant.enums.TenantRole;
import com.knowflow.tenant.enums.TenantStatus;
import com.knowflow.tenant.mapper.SysDepartmentMapper;
import com.knowflow.tenant.mapper.SysTenantMapper;
import com.knowflow.tenant.mapper.SysTenantMemberMapper;
import com.knowflow.tenant.vo.DepartmentVO;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class DepartmentService {

    private final SysDepartmentMapper departmentMapper;
    private final SysTenantMemberMapper memberMapper;
    private final SysTenantMapper tenantMapper;

    @PreAuthorize("hasAuthority('department:read')")
    public List<DepartmentVO> list() {
        TenantContext context = TenantContextHolder.require();
        requireActor(context);
        return departmentMapper.selectByTenantId(context.tenantId()).stream()
                .map(this::toVO)
                .toList();
    }

    @PreAuthorize("hasAuthority('department:create')")
    @Transactional(rollbackFor = Exception.class)
    public DepartmentVO create(CreateDepartmentRequest request) {
        TenantContext context = TenantContextHolder.require();
        SysTenantMember actor = requireActor(context);
        if (actor.getRole() != TenantRole.OWNER && actor.getRole() != TenantRole.ADMIN) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权创建部门");
        }

        if (request.parentId() != null) {
            SysDepartment parent = departmentMapper.selectById(request.parentId());
            if (parent == null
                    || !context.tenantId().equals(parent.getTenantId())
                    || parent.getStatus() != DepartmentStatus.ACTIVE) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "父部门不存在或不可用");
            }
        }

        String name = request.name().trim();
        if (departmentMapper.selectByTenantAndName(context.tenantId(), name) != null) {
            throw new BusinessException(ErrorCode.CONFLICT, "部门名称已存在");
        }

        SysDepartment department = new SysDepartment();
        department.setTenantId(context.tenantId());
        department.setParentId(request.parentId());
        department.setName(name);
        department.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        department.setStatus(DepartmentStatus.ACTIVE);

        try {
            departmentMapper.insert(department);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.CONFLICT, "部门名称已存在", ex);
        }
        return toVO(department);
    }

    private SysTenantMember requireActor(TenantContext context) {
        SysTenantMember actor = memberMapper.selectByTenantAndUser(
                context.tenantId(), context.userId()
        );
        if (actor == null || actor.getStatus() != MemberStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "当前用户不是有效的企业成员");
        }
        SysTenant tenant = tenantMapper.selectById(context.tenantId());
        if (tenant == null || tenant.getStatus() != TenantStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "企业工作空间不存在或已停用");
        }
        return actor;
    }

    private DepartmentVO toVO(SysDepartment department) {
        return new DepartmentVO(
                department.getId(),
                department.getParentId(),
                department.getName(),
                department.getSortOrder(),
                department.getStatus()
        );
    }
}
