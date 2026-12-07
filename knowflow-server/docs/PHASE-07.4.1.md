# Phase 7.4.1 实施报告：成员移除后的 API Key 安全修复

> 日期：2026-12-06  
> 状态：已完成  
> 后端测试：119 个通过  
> 前端：未修改业务代码，type-check / build 通过  
> 数据库迁移：无

---

## 1. 问题

`MemberService.remove()` 只删除 `sys_tenant_member`，未撤销该成员在当前租户创建的 API Key。

`ApiKeyAuthenticationFilter` 只检查：

```text
API Key 哈希、过期、吊销
租户状态
sys_user.status
```

没有检查 `sys_tenant_member`，因此被移除成员仍可能凭旧 API Key 访问 ALL 知识库和 Chat。

---

## 2. 修改文件

### 后端

```text
knowflow-server/src/main/java/com/knowflow/member/service/MemberService.java
knowflow-server/src/main/java/com/knowflow/common/security/ApiKeyAuthenticationFilter.java
```

### 测试

```text
knowflow-server/src/test/java/com/knowflow/member/MemberRemovalApiKeySecurityTest.java
knowflow-server/src/test/java/com/knowflow/member/MemberRemovalTransactionTest.java
```

### 未修改

```text
V1–V4
TenantApiKey / TokenHashService
API Key Header 格式
Security Filter 顺序
ChatProvider / RAG / SSE
前端
```

---

## 3. MemberService.remove() 业务流程

### 修改前

```text
读取 TenantContext
-> 校验操作者
-> 校验目标成员
-> 拒绝移除自己
-> 校验角色可管理
-> 最后一个 OWNER 保护
-> DELETE sys_tenant_member
```

### 修改后

```text
读取 TenantContext
-> 校验操作者
-> 校验目标成员
-> 拒绝移除自己
-> 校验角色可管理
-> 最后一个 OWNER 保护
-> 撤销当前租户该用户创建的 API Key
-> DELETE sys_tenant_member
```

撤销调用复用现有 Mapper：

```java
apiKeyMapper.revokeActiveByTenantAndCreator(
        context.tenantId(), target.getUserId()
);
```

SQL 条件：

```sql
WHERE tenant_id = ?
  AND created_by = ?
  AND revoked_at IS NULL
```

特点：

- 只影响当前租户；
- 只影响目标创建者；
- 已吊销 Key 不重复更新；
- 与成员删除同一事务；
- 删除失败时 Key 撤销回滚。

---

## 4. API Key Filter 成员检查

`ApiKeyAuthenticationFilter` 在检查 `SysUser` 后新增：

```java
SysTenantMember membership = memberMapper.selectByTenantAndUser(
        tenant.getId(), user.getId()
);
if (membership == null || membership.getStatus() != MemberStatus.ACTIVE) {
    // 401
    return;
}
```

查询同时使用：

```text
tenant_id
user_id
```

不能只依赖全局用户状态，也不能使用其他租户的成员关系。

拒绝发生在：

```text
建立 TenantContext 之前
设置 SecurityContext 之前
```

因此不会降级为匿名放行。

---

## 5. Refresh Token 策略

### 当前真实结构

`sys_refresh_token` 没有 `tenant_id`，无法安全地只撤销当前租户的 Refresh Token。

### 最终策略

**成员移除时不全局撤销 Refresh Token。**

原因：

- 全局撤销会同时终止该用户在**其他租户**的会话；
- 用户可能同时属于多个租户；
- JWT Filter 每次请求都会通过 `TenantContextFilter` 校验 `sys_tenant_member`；
- 被移除租户的 JWT 请求会返回 403；
- 其他租户会话保持正常；
- 不引入错误的按租户 SQL，也不新增 V5。

### 影响

- 被移除成员仍可刷新出 Access Token；
- 但访问被移除租户时：
  - JWT 路径由 TenantContextFilter 拒绝（403）；
  - API Key 路径由成员检查/Key 撤销拒绝（401）；
- 其他租户会话保持。

已用测试验证：

- 移除后原租户 JWT 403；
- 其他租户 JWT 200；
- Refresh Token 仍可刷新；
- 刷新后其他租户 200、被移除租户 403。

### 未采用的方案

```text
全局 revokeAllForUser：会误伤其他租户
按租户撤销：当前表没有 tenant_id
新增 V5 给 refresh token 加 tenant_id：超出本阶段最小修复范围
```

---

## 6. 数据库迁移

**未新增数据库迁移。**

原因：

- `tenant_api_key.tenant_id/created_by/revoked_at` 已存在；
- `sys_tenant_member` 已存在；
- 现有 `revokeActiveByTenantAndCreator` 已满足；
- 无新字段/表。

---

## 7. 新增测试

### MemberRemovalApiKeySecurityTest

1. `removingMemberRevokesCurrentTenantKeyButKeepsOtherTenantKeyAndJwt`
   - 用户同时属于租户甲/乙；
   - 两个租户分别创建 Key；
   - 从甲移除；
   - 甲 Key 401；
   - 乙 Key 200；
   - 甲 JWT 403；
   - 乙 JWT 200；
   - Refresh Token 仍可刷新；
   - 刷新后乙 200、甲 403。

2. `filterRejectsActiveKeyWhenMembershipIsMissingOrDisabled`
   - 绕过 Service 直接删除成员关系，Key 未吊销 → 401；
   - 绕过 Service 直接置成员 DISABLED，Key 未吊销 → 401；
   - 证明 Filter 的防御性检查独立生效。

### MemberRemovalTransactionTest

3. `keyRevocationRollsBackWhenMemberDeleteFails`
   - 强制成员删除抛异常；
   - 成员关系仍存在；
   - API Key `revoked_at` 仍为 NULL；
   - 证明 Key 撤销与成员删除同事务回滚。

---

## 8. 测试结果

```text
mvn test
Tests run: 119, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS

mvn package
BUILD SUCCESS

pnpm type-check
✔ vue-tsc --noEmit

pnpm build
✔ built in 7.54s
```

新增 3 个测试，总数从 116 → 119。

---

## 9. 其他租户影响

不受影响：

- 其他租户 API Key 未被撤销；
- 其他租户 JWT 正常；
- 其他租户 Refresh Token 正常；
- 仅当前租户的 Key 和成员关系变化。

---

## 10. 剩余安全边界

1. 移除成员不全局撤销 Refresh Token；这是为避免误伤其他租户。被移除租户的 JWT 访问会 403。
2. 如果产品要求“移除后所有设备立即退出”，需要 V5 给 Refresh Token 增加 tenant_id 或单独的 per-tenant session 表。
3. API Key 审计/IP 白名单/轮换仍未实现，属于 Phase 7.4.2/P2。
4. API Key scopes 前端选择器仍未实现，属于 Phase 7.4.2。

---

## 11. 验收结论

Phase 7.4.1 通过：

```text
移除成员 -> 当前租户 API Key 失效           ✅
其他租户 Key 保持有效                       ✅
Filter 防御性成员关系检查                   ✅
成员不存在/DISABLED 时 Key 401              ✅
同事务撤销，删除失败回滚                    ✅
JWT 多租户回归                              ✅
Refresh Token 策略明确                      ✅
119 tests / package / frontend build        ✅
```
