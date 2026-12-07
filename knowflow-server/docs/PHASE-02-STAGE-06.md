# Phase 2 — 阶段 6 实施报告

> 日期：2026-12-05  
> 范围：成员列表、角色修改、移除成员、Service 层 RBAC、最后 OWNER 保护、方法级权限  
> 状态：已完成，59 个测试、打包和真实 HTTP 验证通过  
> 不包含：邀请、部门（阶段 7）

---

## 1. 新增接口

| 方法 | 路径 | 权限 |
| --- | --- | --- |
| GET | `/api/v1/tenants/members` | `member:read` |
| PUT | `/api/v1/tenants/members/{memberId}/role` | `member:role` |
| DELETE | `/api/v1/tenants/members/{memberId}` | `member:remove` |

全部要求 `X-Tenant-Id`；无合法 TenantContext 时由 Filter/方法安全返回 403。

---

## 2. 双层权限

### 第一层：方法安全

```java
@PreAuthorize("hasAuthority('member:read')")
@PreAuthorize("hasAuthority('member:role')")
@PreAuthorize("hasAuthority('member:remove')")
```

权限码由 `TenantContextFilter` 根据数据库中当前成员角色注入：

- MEMBER：`member:read`
- KNOWLEDGE_MANAGER：`member:read`
- ADMIN：`member:read/invite/role/remove`
- OWNER：全部

### 第二层：Service 权威校验

`MemberService` 在事务内重新查询操作者成员关系、目标成员和租户状态：

- 操作者必须为 ACTIVE 成员；
- 企业必须为 ACTIVE；
- 目标必须属于当前租户；
- ADMIN 不能管理 OWNER/ADMIN；
- ADMIN 不能把成员提升为 ADMIN；
- 不能修改自己的角色；
- 不能移除自己；
- 降级/移除 OWNER 时锁定 `sys_tenant` 行并统计活跃 OWNER；
- 最后一个 OWNER 返回 409。

### 最后 OWNER

`ensureNotLastOwner`：

```text
SELECT sys_tenant ... FOR UPDATE
SELECT count(*) FROM sys_tenant_member
WHERE tenant_id=? AND role='OWNER' AND status='ACTIVE'
```

锁与计数在同一事务，防止两个并发降级同时通过。  
单元测试直接验证了仅剩 1 个 OWNER 时降级返回 `CONFLICT`。

---

## 3. 成员数据读取

`selectMembersByTenantId` 只 JOIN 需要的用户字段：

```text
member id, user id, username, email, display_name,
role, status, department_id, joined_at
```

不查询、不返回 password_hash。  
跨租户 memberId 不会命中当前租户查询，返回 404，不泄露其他企业成员是否存在。

---

## 4. 新增/修改文件

新增：

```text
knowflow-server/src/main/java/com/knowflow/tenant/mapper/MemberRow.java
knowflow-server/src/main/java/com/knowflow/member/dto/UpdateMemberRoleRequest.java
knowflow-server/src/main/java/com/knowflow/member/vo/MemberVO.java
knowflow-server/src/main/java/com/knowflow/member/service/MemberService.java
knowflow-server/src/main/java/com/knowflow/member/controller/MemberController.java

knowflow-server/src/test/java/com/knowflow/member/MemberIntegrationTest.java
knowflow-server/src/test/java/com/knowflow/member/MemberServiceTest.java
knowflow-server/docs/PHASE-02-STAGE-06.md
```

修改：

```text
knowflow-server/src/main/java/com/knowflow/tenant/mapper/SysTenantMemberMapper.java
knowflow-server/src/main/java/com/knowflow/common/config/OpenApiConfig.java
knowflow-server/README.md
README.md
```

未修改 V1/V2/V3 迁移。

---

## 5. 测试结果

实际执行：

```text
mvn test
Tests run: 59, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

```text
mvn package
Tests run: 59, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

新增 5 个测试：

1. OWNER/成员列表、MEMBER 可读成员列表、无 Header 返回 403；
2. OWNER 修改角色、ADMIN 管理低角色、ADMIN 不能管理 OWNER/同级；
3. MEMBER 不能修改角色或移除成员；
4. 自操作 409、跨租户 memberId 404；
5. 最后 OWNER 降级抛出 `CONFLICT`（Service 单元测试）。

原有 54 个认证、Refresh、Tenant、V3、JWT 测试全部保持通过。

---

## 6. 实际 HTTP 验证

真实 jar + 开发库：

```text
listOwner=200 count=3
listMember=200 count=3
memberUpdate=403 {"code":403,"message":"无权执行该操作","data":null}
adminManageLower=ok
adminRemoveOwner=403 {"code":403,"message":"无权移除该成员","data":null}
ownerPromote=ok
ownerRemoveAdmin=ok
ownerSelfRemove=409 {"code":409,"message":"不能移除自己","data":null}
foreignMember=404 {"code":404,"message":"成员不存在","data":null}
```

验证完成后已删除 smoke 用户、企业、成员和 Refresh Token，开发库认证表恢复 0 行。后端进程已停止，Docker 基础设施保持运行。

---

## 7. 已知问题与边界

1. 邀请接口、邀请接受/取消尚未实现（阶段 7）。
2. 部门接口尚未实现（阶段 7）。
3. 没有成员状态禁用/恢复接口；当前只有角色修改和物理移除。
4. 物理删除成员，不保留成员审计快照；后续可增加审计表。
5. 最后 OWNER 保护已实现；由于禁止修改自己，常见触发场景是未来“离开工作空间”或角色转移接口。
6. 成员接口依赖每次请求重新查询成员关系，暂未加缓存。

---

## 8. 下一步（阶段 7）

- 创建邀请；
- 邀请 Token 哈希与过期；
- 接受/取消邀请；
- 同租户邮箱唯一 PENDING；
- 部门列表/创建基础接口；
- 邀请过期、重复接受、跨租户邀请测试。
