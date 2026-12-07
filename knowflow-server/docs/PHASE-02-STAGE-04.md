# Phase 2 — 阶段 4 实施报告

> 日期：2026-12-05  
> 范围：Refresh Token 轮换、重放检测、会话族撤销、退出登录、当前用户  
> 状态：已完成，编译、49 个测试、打包与真实 HTTP 验证通过  
> 不包含：TenantContext、工作空间切换、成员/RBAC（阶段 5/6）

---

## 1. 新增接口

| 方法 | 路径 | 认证 | 说明 |
| --- | --- | --- | --- |
| POST | `/api/v1/auth/refresh` | 匿名 + Refresh Token | 轮换 Token |
| POST | `/api/v1/auth/logout` | Access Token | 撤销当前会话族 |
| GET | `/api/v1/auth/me` | Access Token | 当前用户和工作空间 |

`refresh` 返回：

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "accessToken": "...",
    "refreshToken": "...",
    "tokenType": "Bearer",
    "expiresIn": 1800
  }
}
```

`me` 返回用户、全部可访问工作空间；当前工作空间字段在阶段 5 接入
`X-Tenant-Id` 后填充，当前为 null/空。

---

## 2. Refresh Token 轮换

流程：

```text
refreshToken 明文
→ SHA-256
→ 查询 Token 行（拿 family_id）
→ 锁定 family 最旧 Token 行（会话级互斥）
→ 再次 FOR UPDATE 锁定当前 Token
→ 校验 used_at / revoked_at / expires_at / 用户状态
→ 插入同一 family 的新 Refresh Token
→ 旧 Token 标记 used_at + revoked_at + ROTATED + replaced_by
→ 返回新的 Access/Refresh Token
```

关键安全语义：

- 只有哈希入库，明文只返回一次；
- 旧 Token 永久保留用于重放检测；
- 同一 `family_id` 使用稳定根行锁，避免并发轮换产生分支；
- 并发刷新只有一个赢家；
- 旧 Token 再次使用会撤销整个 family；
- `RefreshTokenException` 使用 `noRollbackFor`，因为“返回 401”与
  “撤销家族必须提交”同时成立；
- Access Token 的 `sid` 对应 family，家族失效后旧 Access Token 立即失效。

### 并发测试

`RefreshTokenConcurrencyIntegrationTest` 用两个真实线程、独立事务同时调用
`rotate(rawToken)`：

```text
一个成功 → RotatedSession
另一个失败 → RefreshTokenException
最终 family 活跃 Token 数 = 0
```

这验证了数据库 family 根行锁和重放撤销的真实行为，而不是只测顺序流程。

### 网络重试

服务端不提供宽限期重放：

- 客户端连接未建立时可安全重试；
- 请求已发出但超时/响应丢失时不自动重试；
- 旧 Token 重试按重放处理，撤销家族并要求重新登录。

该策略已写入 `PHASE-02-DESIGN.md`，服务端测试验证重放后的家族撤销。

---

## 3. 退出登录

```text
POST /api/v1/auth/logout
Authorization: Bearer <accessToken>
```

- 从 Access Token 的 `sid` 获取 family；
- `WHERE family_id = ? AND user_id = ?` 撤销全部活跃 Refresh Token；
- 写入 `LOGOUT`；
- 既有 Access Token 因 family 无活跃记录立即失效。

不需要请求体传 Refresh Token。

---

## 4. 当前用户

```text
GET /api/v1/auth/me
Authorization: Bearer <accessToken>
```

返回：

```text
userInfo
workspaces[]
currentWorkspace（阶段 5 接入租户 Header 后填充）
currentRole（阶段 5）
permissions（阶段 5）
```

当前没有 TenantContext，因此 `currentWorkspace/currentRole` 为 null，
`permissions` 为空列表。

---

## 5. 新增/修改文件

新增：

```text
knowflow-server/src/main/java/com/knowflow/auth/dto/RefreshRequest.java
knowflow-server/src/main/java/com/knowflow/auth/vo/TokenPairVO.java
knowflow-server/src/main/java/com/knowflow/auth/vo/MeVO.java

knowflow-server/src/test/java/com/knowflow/auth/RefreshTokenIntegrationTest.java
knowflow-server/src/test/java/com/knowflow/auth/RefreshTokenConcurrencyIntegrationTest.java

knowflow-server/docs/PHASE-02-STAGE-04.md
```

修改：

```text
knowflow-server/src/main/java/com/knowflow/auth/service/AuthService.java
knowflow-server/src/main/java/com/knowflow/auth/service/RefreshTokenService.java
knowflow-server/src/main/java/com/knowflow/auth/mapper/SysRefreshTokenMapper.java
knowflow-server/src/main/java/com/knowflow/auth/controller/AuthController.java
knowflow-server/src/main/java/com/knowflow/common/config/OpenApiConfig.java
knowflow-server/README.md
README.md
```

未修改 V1/V2/V3 迁移。

---

## 6. 测试结果

实际执行：

```text
mvn test
Tests run: 49, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

```text
mvn package
Tests run: 49, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

新增覆盖：

- Refresh Token 正常轮换；
- 旧 Token 重放撤销整个 family；
- 新 Token 在 family 撤销后也无法刷新；
- 旧 Access Token 立即失效；
- 并发刷新只有一个成功；
- Logout 撤销 Refresh 且 Access 立即失效；
- `/auth/me` 用户/工作空间；
- 无效 Refresh Token；
- 缺失 Refresh Token 返回 400；
- 过期 Refresh Token 标记 `EXPIRED`；
- 原有 41 个测试全部保持通过。

---

## 7. 实际 HTTP 验证

使用真实 jar 和开发库完成：

```text
registerA=200 role=OWNER
meA=200 user=st4a_c5102ftk workspaces=1
refreshA=200 newAccess=358 newRefresh=64
meA2=200
replayOld=401
replayNew=401
meAfterReplay=401

logoutB=200
meAfterLogout=401
refreshAfterLogout=401
```

验证完成后已删除两个 smoke 用户、企业、成员和 Refresh Token；
开发库认证表恢复为 0 行。后端进程已停止，Docker 基础设施保持运行。

---

## 8. 已知问题与边界

1. `/auth/me` 的当前工作空间、角色和权限要等阶段 5 的 TenantContext 才填充。
2. 服务端不提供 Refresh 网络重试宽限期；响应丢失时客户端必须重新登录。
3. 未实现登录限流、密码找回、MFA。
4. Access Token 仍不包含租户/角色；租户权限由阶段 5/6 注入。
5. 未实现 Refresh Token 定期清理任务；过期记录保留用于审计和重放检测。
6. `/auth/refresh` 是匿名接口，但请求体必须携带有效 Refresh Token。

---

## 9. 下一步（阶段 5）

- TenantContext / TenantContextHolder；
- `X-Tenant-Id` 成员关系校验；
- 路径 tenantId 与 Header 一致性；
- 工作空间列表/详情/创建/修改/切换；
- `/auth/me` 的当前工作空间与角色权限；
- 跨租户越权测试。
