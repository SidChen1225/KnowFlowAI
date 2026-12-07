# Phase 7.4.4 实施报告：整体安全回归与文档收尾

> 日期：2026-12-06  
> 状态：已完成  
> 后端测试：131 个通过  
> 前端：type-check / build 通过  
> 数据库迁移：无

---

## 1. 检查范围

### 后端安全

- Spring Security 配置与 Filter 顺序
- JWT Authentication Filter
- TenantContextFilter
- ApiKeyAuthenticationFilter
- Refresh Token 轮换、重放与并发
- CustomUserDetailsService / active family
- MemberService
- KnowledgeAccessService
- KnowledgeBaseService
- DocumentService
- RagRetriever
- ChatStreamService
- ChatProvider / OpenAI-compatible HTTP
- SettingsService
- Flyway V1–V4

### 前端

- Axios Token 注入
- Refresh Token 单飞
- 401 / 403 处理
- SSE fetch 认证
- 登录状态恢复
- 租户切换
- API Key 明文展示
- Mock 生产构建开关
- 前端硬编码密钥检查

### 文档

- 根 README
- 后端 README
- 数据库设计
- API 约定
- Phase 7.4.x 实施报告
- 环境变量说明

---

## 2. 当前安全架构

```text
JwtAuthenticationFilter
  -> TenantContextFilter
  -> ApiKeyAuthenticationFilter
  -> AuthorizationFilter
```

### JWT

- Access Token 仅含 `sub/sid/jti/type/iss/aud/iat/exp`；
- 不信任 Token/Header 中的 tenant/role；
- 每次请求重新检查：
  - 用户 ACTIVE；
  - active refresh family；
  - 租户 ACTIVE；
  - 成员 ACTIVE；
- TenantContext 的角色从 `sys_tenant_member` 加载。

### Refresh Token

- SHA-256 存储；
- 轮换；
- 旧 Token 重放撤销整个 family；
- family root 行锁，保证并发刷新只有一个赢家；
- Logout 撤销当前 family；
- 成员停用撤销全部用户 Refresh Token（表无 tenant_id）。

### API Key

- `kf_` + SecureRandom；
- 只存 SHA-256；
- 支持过期、吊销、scopes、调用统计；
- Filter 检查：
  - Key 存在且未吊销/未过期；
  - 租户 ACTIVE；
  - 创建者用户 ACTIVE；
  - 创建者当前租户成员关系 ACTIVE；
  - Scope 合法且满足接口；
- 不继承 OWNER/ADMIN/部门；
- 只能访问 allowlist 数据面接口。

### 部门 ACL

- `KnowledgeAccessService` 统一判定；
- 知识库列表/详情、文档列表/详情/状态、上传/删除/重试、RAG 检索均经过 ACL；
- RAG SQL 同时过滤 `tenant_id` 与可读 `knowledge_base_id`。

---

## 3. 发现的问题

### P0

**本轮未发现新的 P0 问题。**

重点验证后确认：

- 无跨租户数据读取；
- 无 API Key 认证绕过；
- 无 Scope 绕过；
- 无 Refresh Token 重放；
- 无管理接口越权；
- 未被移除成员通过旧 Key 访问租户。

### P1

1. **成员移除不按租户撤销 Refresh Token**
   - 当前表无 `tenant_id`；
   - 选择不全局撤销，避免误伤其他租户；
   - 被移除租户访问由 TenantContextFilter 返回 403；
   - 已知边界，不是本轮新引入。

2. **文档 Worker 的 stale lock 竞争**
   - 正常路径 `FOR UPDATE SKIP LOCKED` + `document_chunk` 唯一约束；
   - 超长任务超过 stale timeout 时，可能出现两个 Worker 同时处理；
   - 唯一约束会阻止重复 Chunk，但失败状态写入存在竞争窗口；
   - 未在本阶段修改 Worker 架构。

3. **真实 LLM/Embedding/Rerank 未在本环境验证**
   - 当前默认 local providers；
   - OpenAI-compatible 代码存在，但未配置真实 API Key 做端到端验证；
   - 不应把“真实模型已联调”写入文档。

### P2

1. 跨租户 Chat 指定 KB 返回 403，而 KB/文档详情返回 404，安全但状态语义不统一。
2. 前端 Access/Refresh Token 存在 localStorage，存在 XSS 场景下的令牌暴露风险。
3. SSE 401 不会自动 Refresh，只清空登录状态。
4. 无生产级限流、WAF、审计日志、告警。
5. API Key 无审计明细、IP 白名单、轮换。
6. 无 S3/对象存储、OCR、文档去重/版本。
7. 文档下载接口不存在。
8. README/数据库设计存在历史阶段文案，已修正。

---

## 4. 修复的问题

本轮只修复文档/配置陈旧问题，没有修改业务安全代码：

1. 根 README 重写为当前实际功能、架构、启动、配置、测试和限制说明；
2. 新增 `docs/ARCHITECTURE.md`，覆盖架构、ER、多租户、认证、API Key、文档/RAG、ACL、SSE、环境变量；
3. 根 README 不再把 Mock 演示账号写成真实账号；
4. 后端 README 更新 V1–V4、模块目录、当前链路；
5. 数据库设计文档更新 V4 与 Phase 7.4.4；
6. `application.yml` 的 `info.app.phase` 从 Phase 1 更新为 Phase 7.4；
7. `.env.example` 移除过期的 Gemini 注释，补充 Chat/Embedding/Rerank Provider 配置示例；
8. API 约定补充空 `kbIds`、citations `knowledgeBaseId`、部门 ACL 矩阵。

没有修改：

```text
V1–V4
JWT / Refresh Token 算法
API Key 生成/哈希/Header
Security Filter 顺序
ChatProvider / RAG / SSE 主链路
OWNER / ADMIN 权限矩阵
```

---

## 5. 未修复问题及原因

| 问题 | 原因 |
| --- | --- |
| Refresh Token 无 tenant_id | 需要 V5 或独立会话表；本轮不做架构扩展 |
| Worker stale lock 竞争 | 需要重新设计任务 fencing token；超出文档收尾范围 |
| 真实模型未验证 | 无可用真实 API Key；不伪造结果 |
| localStorage Token | 改为 HttpOnly Cookie 会改变前端认证架构 |
| SSE 401 自动刷新 | 需要 SSE 重连与 Refresh 单飞协调，属于后续增强 |
| 限流/审计/WAF | 生产基础设施，不在核心代码范围 |
| API Key 审计/IP/轮换 | 需要 V5 表结构 |
| 文档下载 | 当前没有该接口 |

---

## 6. 修改文件清单

### 文档 / 配置

```text
README.md
knowflow-server/README.md
knowflow-server/docs/ARCHITECTURE.md
knowflow-server/docs/DATABASE-DESIGN.md
knowflow-server/docs/API-CONVENTIONS.md
knowflow-server/docs/PHASE-07.4.4.md
knowflow-server/src/main/resources/application.yml
knowflow-server/.env.example
```

### 后端业务代码

```text
无
```

### 前端业务代码

```text
无
```

### 数据库迁移

```text
无
```

---

## 7. 数据库迁移情况

- V1–V4 完整；
- 未修改任何已执行迁移；
- 未新增 V5；
- 当前部门/API Key/Knowledge ACL 字段已满足安全需求；
- 无历史数据修复 SQL 执行。

---

## 8. 后端测试统计

```text
mvn clean test
Tests run: 131, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS

mvn package
BUILD SUCCESS
```

覆盖：

- Auth / JWT / Refresh Token 轮换与并发；
- TenantContext / 多租户；
- API Key 认证、Scope、过期、吊销、成员移除；
- OWNER/ADMIN 权限；
- 部门 ACL；
- 知识库/文档 ACL；
- RAG / SSE citations；
- 文档流水线；
- Settings / Chat 参数。

---

## 9. 前端构建结果

```text
pnpm type-check  ✅
pnpm build       ✅
```

生产环境：

```text
.env.production
VITE_USE_MOCK=false
```

Mock 默认逻辑仍为“未显式关闭则开启”，生产构建必须保留 `.env.production` 的 `false`。

---

## 10. 安全能力总结

| 能力 | 状态 |
| --- | --- |
| JWT 签名/过期/issuer/audience | ✅ |
| Refresh 轮换/重放检测/并发 | ✅ |
| 用户停用/会话撤销 | ✅ |
| 租户上下文服务端校验 | ✅ |
| API Key 哈希/过期/吊销/Scope | ✅ |
| 成员移除 API Key 失效 | ✅ |
| OWNER/ADMIN 权限矩阵 | ✅ |
| 部门 ACL | ✅ |
| 知识库/文档/RAG ACL | ✅ |
| 跨租户隔离 | ✅ |
| API Key 管理端点隔离 | ✅ |
| 前端 Mock 生产关闭 | ✅ 配置要求 |

---

## 11. 文档更新清单

- 根 README：产品功能、技术栈、架构、模块、安全、文档处理、RAG、启动、配置、测试、限制；
- `docs/ARCHITECTURE.md`：完整架构与运行说明；
- 后端 README：V1–V4、当前模块、当前链路；
- `DATABASE-DESIGN.md`：V4 与当前阶段；
- `API-CONVENTIONS.md`：空 `kbIds`、citations 字段、部门 ACL；
- `.env.example`：Provider 环境变量；
- `application.yml`：当前阶段标识；
- Phase 7.4.4 报告。

---

## 12. 剩余风险

1. 真实模型供应商未在本环境验证；
2. Refresh Token 缺失 tenant_id；
3. Worker stale lock fencing；
4. localStorage Token 的 XSS 风险；
5. 无生产限流/审计/告警；
6. 跨租户 Chat 状态码不完全统一；
7. API Key chat-only 可获取 ALL 知识库 RAG 引用；
8. 无文档下载接口；
9. 前端无组件级单测。

---

## 13. Phase 7.4.4 是否完成

**完成。**

当前项目可以进入：

- 本地完整运行；
- 本地伪模型/真实 PostgreSQL 回归；
- 配置真实 OpenAI-compatible API Key 后的真实 AI 联调（需额外验证供应商兼容性）。

不宣称：

- 生产级安全审计完成；
- 真实模型已在本环境联调；
- 支付/SSO/邮件/审计已实现。
