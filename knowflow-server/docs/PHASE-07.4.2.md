# Phase 7.4.2 实施报告：API Key Scopes 完善

> 日期：2026-12-06  
> 状态：已完成  
> 后端测试：126 个通过  
> 前端：type-check / build 通过  
> 数据库迁移：无

---

## 1. Scope 现状检查

### 存储

`tenant_api_key.scopes`：

```text
VARCHAR(255)，逗号分隔
```

只允许：

```text
chat:use
knowledge:read
```

### 修改前问题

1. 创建 API Key 不传 scopes 会默认两个权限；
2. 显式传空数组也默认两个权限；
3. 数据库中空字符串/空白 scopes 在认证时回退默认两个权限；
4. 前端没有 scope 选择器；
5. 部分非法 stored scope 会被静默忽略。

这是 fail-open 语义，Phase 7.4.2 已修复。

---

## 2. Scope 创建流程

### 前端

创建弹窗新增：

```text
[x] AI 对话权限：允许调用 Chat / RAG 问答
[x] 知识库读取权限：允许读取知识库和文档
```

默认两者选中，但用户可以取消。

约束：

- 至少选择一项，否则前端阻止提交；
- 创建请求真实提交 `scopes`；
- 创建后不可修改；
- 需要变更时吊销旧 Key 并创建新 Key。

请求：

```json
{
  "name": "QMS Readonly",
  "expiresAt": null,
  "scopes": ["knowledge:read"]
}
```

### 后端

`CreateApiKeyRequest.scopes` -> `SettingsService.createApiKey`：

```java
ApiKeyScope.normalize(requestedScopes)
```

规则：

- `null` -> 400；
- 空数组 -> 400；
- 只含空白 -> 400；
- 未知 scope -> 400；
- 合法 scope 去重后保存。

存储示例：

```text
chat:use,knowledge:read
knowledge:read
chat:use
```

---

## 3. Scope 认证流程

`ApiKeyAuthenticationFilter`：

1. 校验 Key Hash；
2. 校验 `revoked_at/expires_at`；
3. 校验租户状态；
4. 校验创建者全局状态；
5. 校验当前租户成员关系 ACTIVE；
6. 严格解析 scopes；
7. 判断当前接口所需 scope；
8. 建立 TenantContext 和 SecurityContext。

严格解析：

```java
List<String> scopes = ApiKeyScope.parseStored(key.getScopes());
if (scopes.isEmpty()) {
    // 401
}
if (!scopes.containsAll(requiredScopes(request))) {
    // 403
}
```

---

## 4. fail-closed 修复

| 输入/存储 | 结果 |
| --- | --- |
| 创建时 `scopes: null` | 400 |
| 创建时 `scopes: []` | 400 |
| 创建时 `scopes: ["", "  "]` | 400 |
| 创建时未知 scope | 400 |
| 创建时重复合法 scope | 去重后保存 |
| 数据库 NULL | 认证 401 |
| 数据库空字符串 | 认证 401 |
| 数据库纯空白 | 认证 401 |
| 数据库未知 scope | 认证 401 |
| 合法 + 未知混合 | 认证 401 |
| 合法 + 空段（如 `chat:use,`） | 认证 401 |
| 无任何有效 scope | 认证 401 |
| 合法但缺少当前接口 scope | 403 |

不再存在“空数据默认授予两个权限”的路径。

---

## 5. 接口权限矩阵

| 接口 | Scope |
| --- | --- |
| `POST /chat/stream` | `chat:use` |
| `GET /knowledge-bases` | `knowledge:read` |
| `GET /knowledge-bases/{id}` | `knowledge:read` |
| `GET /knowledge-bases/{id}/documents` | `knowledge:read` |
| `GET /documents/{id}` | `knowledge:read` |
| `GET /documents/{id}/status` | `knowledge:read` |
| `/settings/**` | 拒绝 |
| `/tenants/**` | 拒绝 |
| `/members/**` | 拒绝 |
| `/usage/**` | 拒绝 |
| `/dashboard/**` | 拒绝 |
| `/auth/**` | 拒绝 |

### Chat 语义确认

当前 Chat 只要求 `chat:use`。

原因：

- 产品目标明确要求“只有 chat:use 可以访问 Chat”；
- RAG 检索是 Chat 内部行为；
- `knowledge:read` 用于直接读取知识库/文档接口。

这意味着 chat-only Key 可以通过 Chat 获取引用片段，但不能直接调用知识库读取 API。该边界已在测试中固定。

---

## 6. 数据库变更

**无新增迁移。**

原因：

- `tenant_api_key.scopes` 已存在；
- 不需要新增字段；
- 不做破坏性历史数据更新；
- 历史合法 scope 保持可用；
- 历史 NULL/空白/未知 scope 由 Filter fail-closed 拒绝。

V1–V4 未修改。

---

## 7. 测试结果

```text
mvn test
Tests run: 126, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS

mvn package
BUILD SUCCESS
```

新增测试：

- `ApiKeyScopeTest`（4）
  - normalize null/empty/unknown；
  - 去重；
  - parseStored NULL/空白/未知/空段；
  - 合法 scope。
- `ApiKeyAuthIntegrationTest` 新增 3 个：
  - 创建 explicit scope、空数组、缺失、未知、重复；
  - chat-only / knowledge-only 独立鉴权；
  - 数据库非法 scope 全部 401。

原有回归：

- `ApiKeyFilterChainIntegrationTest`
- `MemberRemovalApiKeySecurityTest`
- `SettingsIntegrationTest`
- `MemberStatusIntegrationTest`

全部通过。

---

## 8. 前端验证

真实浏览器：

```text
默认两个 Scope 均选中                      ✅
取消全部 Scope 后提交被阻止                ✅
只选 chat:use 创建成功                     ✅
只选 knowledge:read 创建成功               ✅
列表展示实际 Scope                         ✅
刷新页面后 Scope 不丢失                    ✅
无 4xx/5xx 资源响应                         ✅
无 JS 错误                                  ✅
```

---

## 9. 安全回归

| 项目 | 结果 |
| --- | --- |
| 多租户隔离 | ✅ |
| 过期 Key | ✅ 401 |
| 吊销 Key | ✅ 401 |
| 成员移除 Key | ✅ 401 |
| 其他租户 Key | ✅ 不受影响 |
| API Key 管理端点 | ✅ 403 |
| X-Tenant-Id 伪造 | ✅ 403 |
| JWT 认证 | ✅ 不受影响 |
| Chat / SSE | ✅ |
| Settings | ✅ |

---

## 10. 修改文件

### 后端

```text
common/security/ApiKeyAuthenticationFilter.java
chat/controller/ChatController.java
settings/enums/ApiKeyScope.java
```

### 前端

```text
src/api/modules/settings.ts
src/api/mock/index.ts
src/views/settings/SettingsView.vue
```

### 测试

```text
src/test/java/com/knowflow/settings/ApiKeyScopeTest.java
src/test/java/com/knowflow/settings/ApiKeyAuthIntegrationTest.java
```

### 文档

```text
docs/PHASE-07.4.2.md
docs/API-CONVENTIONS.md
```

---

## 11. 遗留问题

1. `chat:use` 单独允许 Chat，因此 Chat 的 RAG 引用可以间接读取 ALL 知识库片段；这是当前产品 scope 语义。若要求 Chat 也必须有 `knowledge:read`，需要重新调整权限矩阵和测试。
2. API Key 审计、IP 白名单、Key 轮换仍未实现。
3. 历史非法 scope 不做自动修复，只在认证时拒绝；如需清理，应单独提供 SQL 和影响分析。
4. 前端没有正式组件单测，使用真实浏览器 E2E 验证。

---

## 12. 验收结论

```text
前端 Scope 选择                         ✅
创建请求传递 scopes                     ✅
空/未知 scope 创建 400                  ✅
数据库异常 scope 认证 401               ✅
合法缺权限 403                          ✅
Chat / 知识库 scope 独立                 ✅
列表/刷新回显                           ✅
126 tests / package / frontend build    ✅
```

Phase 7.4.2 完成，可以进入 Phase 7.4.3（部门 ACL 回归）。
