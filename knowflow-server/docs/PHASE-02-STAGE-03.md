# Phase 2 — 阶段 3 实施报告

> 日期：2026-12-05  
> 范围：注册、登录、默认工作空间、OWNER 关系、BCrypt、登录会话签发  
> 状态：已完成，编译、测试、打包与真实 HTTP 验证通过  
> 不包含：Refresh Token 轮换、Logout、/auth/me（阶段 4）

---

## 1. 本阶段交付

| 内容 | 结果 |
| --- | --- |
| `POST /api/v1/auth/register` | 已实现 |
| `POST /api/v1/auth/login` | 已实现 |
| 用户名/邮箱大小写规范化 | 已实现 |
| BCrypt 密码哈希 | 已实现 |
| 注册事务 | 已实现 |
| 默认工作空间 | 已实现 |
| 默认 OWNER 成员关系 | 已实现 |
| 登录会话（Refresh Token 家族）签发 | 已实现 |
| Access Token 签发 | 已实现 |
| 登录工作空间列表/权限 | 已实现 |
| Refresh/Logout/Me | 未实现 |

---

## 2. 注册流程

```text
POST /api/v1/auth/register
  → Jakarta Validation
  → username/email trim + lowercase
  → 预检查用户名/邮箱
  → BCrypt(12) 哈希密码
  → 插入 sys_user
  → 插入默认 sys_tenant
  → 插入 sys_tenant_member(OWNER, ACTIVE)
  → 创建 Refresh Token 家族 + 只存 SHA-256
  → 签发 Access Token（sid = family_id）
  → 返回用户、工作空间、Token
```

同一事务覆盖用户、企业、成员、Refresh Token 和 Access Token 生成。
任何失败都会回滚，不会留下半个租户或孤立成员关系。

默认值：

```text
tenant.name = "<username> 的工作空间"
tenant.slug = "ws-<random12>"
tenant.plan = TEAM
tenant.status = ACTIVE
member.role = OWNER
member.status = ACTIVE
```

---

## 3. 登录流程

```text
POST /api/v1/auth/login
  → 根据 account 查询用户名或邮箱
  → DaoAuthenticationProvider + BCrypt
  → 校验 ACTIVE
  → 更新 last_login_at
  → 创建新的 Refresh Token 家族
  → 签发 Access Token
  → 返回工作空间列表和该工作空间权限
```

登录失败统一返回：

```json
{"code":401,"message":"账号或密码错误","data":null}
```

用户不存在、密码错误、用户停用都使用同一提示。

---

## 4. 认证响应

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "accessToken": "...",
    "refreshToken": "...",
    "tokenType": "Bearer",
    "expiresIn": 1800,
    "userInfo": {
      "id": 1,
      "username": "testuser",
      "email": "test@example.com",
      "displayName": "testuser",
      "status": "ACTIVE"
    },
    "workspaces": [
      {
        "id": 1001,
        "name": "testuser 的工作空间",
        "slug": "ws-...",
        "plan": "TEAM",
        "role": "OWNER",
        "permissions": ["tenant:read", "..."]
      }
    ]
  }
}
```

- 不返回密码或密码哈希。
- Refresh Token 明文只在响应中出现一次，数据库只保存 SHA-256。
- Access Token 的 `sid` 指向新建的 Refresh Token family。

---

## 5. 新增/修改文件

新增：

```text
knowflow-server/src/main/java/com/knowflow/auth/controller/AuthController.java
knowflow-server/src/main/java/com/knowflow/auth/service/AuthService.java
knowflow-server/src/main/java/com/knowflow/auth/service/RefreshTokenService.java
knowflow-server/src/main/java/com/knowflow/auth/service/TokenHashService.java
knowflow-server/src/main/java/com/knowflow/auth/dto/RegisterRequest.java
knowflow-server/src/main/java/com/knowflow/auth/dto/LoginRequest.java
knowflow-server/src/main/java/com/knowflow/auth/vo/AuthResultVO.java
knowflow-server/src/main/java/com/knowflow/auth/vo/UserInfoVO.java
knowflow-server/src/main/java/com/knowflow/auth/vo/WorkspaceVO.java

knowflow-server/src/test/java/com/knowflow/auth/AuthIntegrationTest.java
knowflow-server/docs/PHASE-02-STAGE-03.md
```

修改：

```text
knowflow-server/src/main/java/com/knowflow/common/security/SecurityConfig.java
knowflow-server/src/main/java/com/knowflow/user/mapper/SysUserMapper.java
knowflow-server/README.md
README.md
```

未修改 V1/V2/V3 迁移。

---

## 6. 测试结果

实际执行：

```text
mvn test
Tests run: 41, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

```text
mvn package
Tests run: 41, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

新增 5 个认证集成测试：

1. 注册创建用户、默认企业、OWNER、Refresh 家族，Access Token 可访问受保护接口；
2. 重复邮箱和重复用户名返回 409，且事务不留下额外用户/企业/成员；
3. 邮箱登录、用户名大写登录均成功；
4. 错误密码返回统一 401；
5. 停用用户不能登录。

原有 36 个安全、JWT、V3、Mapper、响应测试全部继续通过。

---

## 7. 真实 HTTP 验证

使用实际 jar 和开发库：

```text
POST /api/v1/auth/register
→ 200
→ user=smoke_5e94y613
→ workspaces=1
→ role=OWNER
→ accessToken 长度 358
→ refreshToken 长度 64

POST /api/v1/auth/login
→ 200
→ role=OWNER
→ tokenType=Bearer
→ expiresIn=1800

POST /api/v1/auth/login（错误密码）
→ 401
→ {"code":401,"message":"账号或密码错误","data":null}
```

验证完成后已删除 smoke 用户、企业、成员和 Refresh Token，开发库认证表恢复为 0 行。

---

## 8. 已知问题与边界

1. `RefreshTokenService` 当前只负责创建会话族，不提供 `/auth/refresh` 轮换；阶段 4 实现。
2. `/auth/logout`、`/auth/me` 尚未实现。
3. 登录限流、密码找回、MFA 未实现。
4. 注册用户名/邮箱会在应用层统一转小写；响应中返回规范化后的值。
5. Access Token 不包含租户或角色；工作空间角色来自登录响应，后续请求仍由 TenantContext 重新校验。
6. 当前登录响应一次返回全部可访问工作空间；切换工作空间仍由阶段 5 `/tenants/switch` 完成。

---

## 9. 下一步（阶段 4）

- `POST /api/v1/auth/refresh` 轮换；
- 旧 Token 重放检测与家族撤销；
- `POST /api/v1/auth/logout`；
- `GET /api/v1/auth/me`；
- 并发刷新、网络重试语义、会话族测试。
