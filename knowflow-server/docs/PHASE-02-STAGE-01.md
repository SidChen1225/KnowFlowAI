# Phase 2 — 阶段 1 实施报告

> 日期：2026-12-05  
> 范围：V3 迁移、认证/租户实体、枚举、Mapper、测试基础设施  
> 状态：已完成，编译与测试通过，等待进入阶段 2

---

## 1. 本阶段交付

| 内容 | 结果 |
| --- | --- |
| V3 Flyway 迁移 | 已新增并应用 |
| 用户/租户/成员/部门/Refresh Token/邀请实体 | 已新增 |
| 枚举与集中角色权限定义 | 已新增 |
| Mapper | 已新增 6 个 |
| 测试数据库 | `knowflow_test`、`knowflow_migration_test` |
| 测试 | 13 个通过 |
| 开发库 | 已升级到 V3，健康检查通过 |
| 业务 API | 本阶段不包含 |

---

## 2. V3 迁移

文件：

```text
src/main/resources/db/migration/V3__auth_security_and_username.sql
```

内容：

1. `sys_user.username`
   - 先加可空列；
   - 已有用户回填 `user_<id>`；
   - 设置 `NOT NULL`；
   - 增加小写格式检查；
   - 增加 `lower(username)` 唯一索引。
2. `sys_refresh_token`
   - 增加 `family_id UUID`，回填 `gen_random_uuid()`，设置 `NOT NULL`；
   - 增加 `used_at`、`revoked_reason`、`replaced_by_token_id`；
   - `tenant_id` 改为可空；
   - 增加家族、活跃家族、替换链索引。
3. `sys_tenant_invitation`
   - 先将重复 `PENDING` 邀请标记为 `REVOKED`；
   - 创建 `(tenant_id, lower(email)) WHERE status='PENDING'` 唯一索引。

V1、V2 未修改。开发库已实际执行 V3，`flyway_schema_history` 为 `1 true / 2 true / 3 true`。

---

## 3. 新增实体与枚举

### 实体

```text
com.knowflow.user.entity.SysUser
com.knowflow.tenant.entity.SysTenant
com.knowflow.tenant.entity.SysTenantMember
com.knowflow.tenant.entity.SysDepartment
com.knowflow.auth.entity.SysRefreshToken
com.knowflow.member.entity.SysTenantInvitation
```

全部继承 `BaseEntity`，使用 `@TableId(type = IdType.AUTO)`，表名显式声明，`createdAt/updatedAt` 由现有 `AuditMetaObjectHandler` 填充。

### 枚举

```text
UserStatus
TenantPlan
TenantStatus
MemberStatus
DepartmentStatus
InvitationStatus
TenantRole
TenantPermission
```

`TenantRole` 集中定义：

- rank
- 权限集合
- `canInvite`
- `canManage`

已按确认规则实现：

- OWNER 可邀请 ADMIN；
- ADMIN 只能邀请 KM/MEMBER；
- OWNER 永不可被邀请；
- ADMIN 不能管理 OWNER/同级 ADMIN。

### UUID 处理

新增：

```text
com.knowflow.common.mybatis.UuidTypeHandler
```

当前 MyBatis 版本没有可直接使用的 UUID TypeHandler；PostgreSQL `uuid` 需要 `setObject(UUID)` 与 `getObject(..., UUID.class)`。已在 `application.yml` 注册 `type-handlers-package`，并在 `familyId` 字段显式指定。

---

## 4. Mapper

| Mapper | 关键方法 |
| --- | --- |
| `SysUserMapper` | `findByAccount`，用户名/邮箱大小写不敏感 |
| `SysTenantMapper` | `selectByIdForUpdate`，最后 OWNER 并发锁 |
| `SysTenantMemberMapper` | 成员查询、OWNER 计数、工作空间投影 |
| `SysDepartmentMapper` | 按租户查询部门 |
| `SysRefreshTokenMapper` | Token 哈希查询/加锁、家族根行锁、活跃族判断、家族撤销 |
| `SysTenantInvitationMapper` | 邀请 Token 加锁、PENDING 查询、租户邀请列表 |

`WorkspaceMembershipRow` 独立为只读投影，避免 join 结果被误当作可更新实体。

---

## 5. 测试基础设施

新增：

```text
scripts/create-test-dbs.ps1
src/test/resources/application-test.yml
src/test/java/.../Phase2PersistenceIntegrationTest.java
src/test/java/.../V3MigrationCompatibilityTest.java
src/test/java/.../TenantRoleTest.java
```

测试库：

- `knowflow_test`：Spring Boot + Flyway + Mapper
- `knowflow_migration_test`：先迁移到 V2，插入历史数据，再迁移到 V3

当前执行环境的进程无法打开 Windows Docker named pipe，因此没有使用 Testcontainers；改为连接 Docker PostgreSQL 中独立的测试库。该限制不影响业务测试断言；具备 Docker socket 的 CI 可换回 Testcontainers。

运行前：

```powershell
.\scripts\create-test-dbs.ps1
mvn test
```

---

## 6. 测试结果

实际执行：

```text
mvn test
Tests run: 13, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

覆盖：

- 原有 `ApiResponse` 2 个测试
- 原有 `PageResponse` 2 个测试
- `TenantRole` 权限/邀请范围 3 个测试
- V3 元数据、枚举映射、用户大小写查询、租户/成员/部门、Refresh 家族、邀请唯一约束 5 个测试
- V2 → V3 legacy 数据兼容 1 个测试

实际执行：

```text
mvn package
Tests run: 13, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

---

## 7. 开发库验证

启动 jar 后 Flyway 实际执行 V3：

```text
Current version of schema "public": 2
Migrating schema "public" to version "3 - auth security and username"
Successfully applied 1 migration ... now at version v3
```

验证：

```text
/api/v1/system/health = 200
username is_nullable = NO
sys_refresh_token.tenant_id is_nullable = YES
sys_refresh_token.family_id is_nullable = NO
uk_tenant_invitation_pending_email = 1
auth tables = 0 rows
```

---

## 8. 已知问题与注意事项

1. V3 已经应用到开发库；因当前认证表为 0 行，没有数据迁移风险。
2. `username` 由后续 Service 统一 `trim + lowercase` 后写入；Mapper 不自动改写调用方输入。
3. 邮箱查询使用 `lower(email)`；历史邮箱不强制改写，避免迁移阶段产生唯一键冲突。
4. Refresh Token 的 `tenant_id` 可作为登录初始工作空间审计字段，可为空，不参与授权。
5. 测试库脚本必须在 Docker PostgreSQL 启动后执行。
6. 本阶段尚未加入 Spring Security、JWT、Controller 或 Service；访问 `/api/v1` 仍没有认证保护，阶段 2 才会建立安全链。
7. 测试报告中的 13 个测试为本阶段实际执行结果，不是模拟结果。

---

## 9. 下一步（阶段 2）

- 引入 Spring Security、JJWT、spring-security-test
- 配置 `SecurityFilterChain`、CORS、401/403 JSON
- 实现 JWT Provider、JWT Filter、UserDetails
- 建立匿名/认证接口边界
- 执行编译与安全骨架测试
