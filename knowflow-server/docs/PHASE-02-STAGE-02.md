# Phase 2 — 阶段 2 实施报告

> 日期：2026-12-05  
> 范围：Spring Security、JWT 验证骨架、401/403 统一响应、CORS、匿名白名单  
> 状态：已完成，编译、测试、打包与运行验证通过

---

## 1. 本阶段交付

| 内容 | 结果 |
| --- | --- |
| Spring Security 6 | 已接入 |
| JJWT 0.13.0 | 已接入 |
| spring-security-test | 已接入 |
| JWT_SECRET 环境变量校验 | 已实现 |
| Access Token 签发/校验 | 已实现 |
| JWT 认证过滤器 | 已实现 |
| 统一 JSON 401/403 | 已实现 |
| CORS 预检 | 已验证 |
| 匿名接口白名单 | 已实现 |
| 方法级权限 | `@EnableMethodSecurity` 已启用 |
| 注册/登录/Refresh API | **未实现，属于阶段 3/4** |

---

## 2. 安全链设计

```text
RequestIdFilter（Servlet Filter，最高优先级）
  → Spring Security FilterChain
      → JwtAuthenticationFilter
      → AuthorizationFilter
  → Controller
```

`JwtAuthenticationFilter` 使用 `FilterRegistrationBean#setEnabled(false)`，
只存在于 Security FilterChain，避免 Boot 将其再次注册为普通 Servlet Filter。
`RequestIdFilter` 保持 `Ordered.HIGHEST_PRECEDENCE`，因此 401/403 响应同样带有
`X-Request-Id`。

### 匿名白名单

```text
POST /api/v1/auth/register
POST /api/v1/auth/login
POST /api/v1/auth/refresh
GET  /api/v1/system/health
GET  /api/v1/system/info
/actuator/health
/actuator/info
/v3/api-docs
/swagger-ui/**
/error
```

`OPTIONS /**` 全部放行用于 CORS 预检。  
`/api/v1/auth/logout`、`/api/v1/auth/me` 以及其他所有接口默认需要认证。

---

## 3. JWT 设计

### Access Token claims

```text
sub          userId
jti          随机 UUID
sid          Refresh Token family UUID
token_type   ACCESS
iss          knowflow-server
aud          knowflow-web
iat / exp
```

### 校验内容

- HMAC 签名；
- 过期时间；
- issuer；
- audience；
- `token_type == ACCESS`；
- `sub / sid / jti / iat / exp` 必须存在；
- 用户必须存在且状态为 `ACTIVE`；
- `sid` 对应的 Refresh Token 家族必须仍有有效 Token。

因此退出登录、Refresh 重放或会话族撤销后，已签发的 Access Token 会立即失效。

### 密钥

```yaml
knowflow:
  security:
    jwt:
      secret: ${JWT_SECRET}
      issuer: ${JWT_ISSUER:knowflow-server}
      audience: ${JWT_AUDIENCE:knowflow-web}
      access-token-ttl: ${JWT_ACCESS_TTL:30m}
      refresh-token-ttl: ${JWT_REFRESH_TTL:30d}
```

- 无生产默认密钥。
- Base64 解码后至少 32 字节。
- 缺失、Base64 非法或长度不足时，`JwtProperties` 校验失败，应用启动失败。
- 本地 `.env` 通过 `spring.config.import=optional:file:./.env[.properties]` 加载；
  `.env` 已被 Git 忽略。
- 生产环境使用真实进程环境变量或密钥管理服务。

---

## 4. 401/403 统一响应

`SecurityResponseWriter` 使用现有 `ObjectMapper` 输出：

```json
{"code":401,"message":"未登录或登录状态已失效","data":null}
```

```json
{"code":403,"message":"无权执行该操作","data":null}
```

- `RestAuthenticationEntryPoint` 处理未认证/无效 Token；
- `RestAccessDeniedHandler` 处理 Filter 层拒绝；
- `GlobalExceptionHandler` 增加 `AccessDeniedException` 处理作为 MVC/方法级兜底；
- 响应包含 `Cache-Control: no-store` 与 `X-Request-Id`。

---

## 5. CORS

新增 Security 使用的 `CorsConfigurationSource`：

- 复用 `KnowFlowProperties.cors.allowed-origins`；
- 允许方法：GET/POST/PUT/PATCH/DELETE/OPTIONS；
- 允许所有请求头；
- 暴露 `X-Request-Id`；
- 允许 credentials；
- 预检缓存 3600 秒。

现有 MVC `WebConfig` 保留，Security CORS 与 MVC CORS 使用同一配置项。

---

## 6. 新增/修改文件

新增：

```text
knowflow-server/src/main/java/com/knowflow/common/security/JwtProperties.java
knowflow-server/src/main/java/com/knowflow/common/security/JwtTokenProvider.java
knowflow-server/src/main/java/com/knowflow/common/security/JwtAuthenticationFilter.java
knowflow-server/src/main/java/com/knowflow/common/security/CustomUserDetails.java
knowflow-server/src/main/java/com/knowflow/common/security/CustomUserDetailsService.java
knowflow-server/src/main/java/com/knowflow/common/security/SecurityConfig.java
knowflow-server/src/main/java/com/knowflow/common/security/SecurityPaths.java
knowflow-server/src/main/java/com/knowflow/common/security/SecurityResponseWriter.java
knowflow-server/src/main/java/com/knowflow/common/security/RestAuthenticationEntryPoint.java
knowflow-server/src/main/java/com/knowflow/common/security/RestAccessDeniedHandler.java

knowflow-server/src/test/java/com/knowflow/common/security/JwtPropertiesValidationTest.java
knowflow-server/src/test/java/com/knowflow/common/security/JwtTokenProviderTest.java
knowflow-server/src/test/java/com/knowflow/common/security/SecurityIntegrationTest.java
knowflow-server/src/test/java/securitytest/SecurityProbeController.java

knowflow-server/docs/PHASE-02-STAGE-02.md
```

修改：

```text
knowflow-server/pom.xml
knowflow-server/.env
knowflow-server/.env.example
knowflow-server/src/main/resources/application.yml
knowflow-server/src/test/resources/application-test.yml
knowflow-server/src/main/java/com/knowflow/common/exception/GlobalExceptionHandler.java
knowflow-server/README.md
```

未修改 V1/V2/V3 迁移，未新增业务 Controller。

---

## 7. 测试结果

实际执行：

```text
mvn test
Tests run: 36, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

```text
mvn package
Tests run: 36, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

覆盖：

- 匿名接口可访问；
- 匿名接口即使携带无效 Bearer Token 也保持可访问；
- 未认证访问受保护接口返回统一 401；
- 无效 JWT 返回 401；
- 过期 JWT 返回 401；
- 用户不存在返回 401；
- 用户停用返回 401；
- 会话族已撤销返回 401；
- 有效 JWT 可访问受保护接口；
- 已认证但缺少 `ROLE_ADMIN` 返回统一 403；
- CORS 预检无认证通过；
- JWT_SECRET 缺失/过短/非法 Base64 启动失败；
- 合法 JWT_SECRET 绑定成功；
- 签名、issuer、audience、token 类型、过期、格式错误校验；
- 原有 V3/Mapper/响应测试保持通过。

---

## 8. 运行验证

使用 `.env` 中的本地 JWT_SECRET 启动成功：

```text
Tomcat started on port 8080
Filter jwtFilterRegistration was not registered (disabled)
Started KnowFlowApplication
```

HTTP 验证：

```text
GET /api/v1/system/health               200
GET /api/v1/system/info                 200
GET /api/v1/system/info + invalid JWT   200（匿名接口忽略 Token）
GET /api/v1/test/protected              401
401 body = {"code":401,"message":"未登录或登录状态已失效","data":null}
/swagger-ui.html                        302 → 200
/v3/api-docs                            200
401 响应带 X-Request-Id
```

> `/api/v1/test/protected` 是测试探针，不存在于生产代码；生产环境对未认证的未知 API 同样先返回 401，认证后才进入 404。

---

## 9. 已知问题与边界

1. 本阶段没有注册/登录接口，因此无法通过真实 HTTP 获取 Access Token；
   JWT 集成测试通过测试代码创建用户与 Refresh Token 家族。
2. `CustomUserDetails#getAuthorities()` 当前为空；租户角色将在阶段 5/6 由
   `TenantContextFilter` 注入。403 测试使用测试端点验证方法级权限生效。
3. BCryptPasswordEncoder 已配置但尚未被登录流程使用。
4. JWT 每次请求会查询用户和活跃 Refresh Token 家族；这是为了即时撤销，
   后续可增加 Redis 缓存，但数据库仍是授权真源。
5. `/api/v1/auth/logout` 与 `/api/v1/auth/me` 已在安全规则中保持受保护状态，
   但 Controller 要到阶段 3/4 才实现。
6. 未实现登录限流、密码找回、MFA；不在本阶段范围。

---

## 10. 下一步（阶段 3）

- 注册 DTO 与事务；
- 用户、默认工作空间、OWNER 成员关系同事务创建；
- 登录、BCrypt、AuthenticationManager；
- 登录响应（Access/Refresh Token、用户信息、工作空间）；
- 注册/登录 Controller 与测试。

本阶段不提前实现上述内容。
