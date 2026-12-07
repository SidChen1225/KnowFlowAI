# Phase 7.4.3 实施报告：部门 ACL 安全回归

> 日期：2026-12-06  
> 状态：已完成  
> 后端测试：131 个通过  
> 前端：type-check / build 通过  
> 数据库迁移：无

---

## 1. 当前部门 ACL 实现情况

实际实现已覆盖：

```text
sys_department
sys_tenant_member.department_id
knowledge_base.visibility
knowledge_base_department
document.knowledge_base_id
```

关键代码：

```text
KnowledgeBaseService
DocumentService
KnowledgeAccessService
RagRetriever
ChatStreamService
KnowledgeBaseDepartmentMapper
DocumentMapper
```

检查结论：

- 知识库列表、详情按 ACL 过滤；
- 文档列表、详情、状态、上传、删除、重试继承 KB ACL；
- RAG 先计算可读知识库 ID，再放入 SQL；
- SQL 同时限制 `tenant_id` 和 `kb_id IN (:kbIds)`；
- API Key 使用 `MEMBER + departmentId=null`，只能读取 ALL；
- 跨租户资源按现有 404/403 策略拒绝。

未发现可绕过 ACL 读取其他部门数据的路径。

---

## 2. 发现的问题

### 问题 1：空 kbIds 被解释为“全部可读知识库”

**位置：**

```text
RagRetriever.retrieve()
```

修改前：

```java
if (requestedKbIds != null && !requestedKbIds.isEmpty()) {
    // filter
}
```

`kbIds: []` 与“未传 kbIds”语义相同，会检索当前用户全部可读知识库。

**风险：**

不是跨部门泄露，因为仍限制在可读 KB；但接口语义不明确，调用方可能误以为空数组表示“不限制”。

**修复：**

```java
if (requestedKbIds != null && requestedKbIds.isEmpty()) {
    throw new BusinessException(ErrorCode.BAD_REQUEST, "kbIds 不能为空数组");
}
```

`null`（未传）仍表示“当前用户全部可读知识库”。

### 问题 2：SSE citations 缺少 knowledgeBaseId

**位置：**

```text
CitationVO
ChatStreamService.citations()
ConversationService.toCitation()
```

原 CitationVO 只有 `kbName`，没有 `knowledgeBaseId`，无法直接从 citation 断言知识库范围。

**修复：**

- `CitationVO` 增加 `knowledgeBaseId`；
- SSE citations 和历史消息 citations 都返回该字段；
- 前端 `Citation` 增加可选 `knowledgeBaseId`。

---

## 3. 修改文件清单

### 后端

```text
chat/rag/RagRetriever.java
chat/vo/CitationVO.java
chat/service/ChatStreamService.java
chat/service/ConversationService.java
```

### 前端

```text
src/types/index.ts
src/api/adapters.ts
```

### 测试

```text
src/test/java/com/knowflow/department/DepartmentAclSecurityIntegrationTest.java
```

### 数据库迁移

```text
无
```

---

## 4. 权限矩阵

测试租户中有 A/B/C 三个部门和四个知识库。

| 用户 | KB-ALL | KB-A | KB-B | KB-AB |
| --- | --- | --- | --- | --- |
| 用户 A（部门 A，MEMBER） | 允许 | 允许 | 拒绝 | 允许 |
| 用户 B（部门 B，MEMBER） | 允许 | 拒绝 | 允许 | 允许 |
| 用户 C（部门 C，MEMBER） | 允许 | 拒绝 | 拒绝 | 拒绝 |
| ADMIN | 允许 | 允许 | 允许 | 允许 |
| OWNER | 允许 | 允许 | 允许 | 允许 |
| KNOWLEDGE_MANAGER（部门 A） | 允许 | 允许 | 拒绝 | 允许 |
| API Key（MEMBER，无部门） | 允许 | 拒绝 | 拒绝 | 拒绝 |

角色边界：

- ADMIN/OWNER 拥有跨部门数据读取；
- KNOWLEDGE_MANAGER 仍受部门 ACL 限制，不是跨部门管理员；
- API Key 不继承创建者部门或管理角色；
- API Key 只能读取 ALL 知识库。

---

## 5. 知识库 ACL 测试结果

`DepartmentAclSecurityIntegrationTest` 验证：

| 场景 | 结果 |
| --- | --- |
| A 列表仅 ALL/A/AB | ✅ |
| B 列表仅 ALL/B/AB | ✅ |
| C 列表仅 ALL | ✅ |
| ADMIN 列表全部 | ✅ |
| OWNER 列表全部 | ✅ |
| KM 部门 A 列表 ALL/A/AB | ✅ |
| A 直接请求 KB-B | 403 |
| B 直接请求 KB-A | 403 |
| C 直接请求 KB-AB | 403 |
| A 请求 KB-A | 200 |
| ADMIN 请求 KB-B | 200 |
| KM 请求 KB-B | 403 |
| A 创建知识库 | 403（无 manage 权限） |
| KM 更新 KB-B | 403（ACL） |
| ADMIN 更新 KB-B | 200 |
| KM 删除 KB-B | 403（无删除权限） |

---

## 6. 文档 ACL 测试结果

| 场景 | 结果 |
| --- | --- |
| A 读取 KB-A 文档 | 200 |
| A 读取 KB-B 文档 | 403 |
| B 读取 KB-B 文档 | 200 |
| B 读取 KB-A 文档 | 403 |
| C 读取 A/B 文档 | 403 |
| A 查询 KB-B 文档列表 | 403 |
| A 查询 KB-B 文档状态 | 403 |
| KM 向 KB-B 上传文档 | 403 |
| KM 删除 KB-B 文档 | 403 |
| KM 重试 KB-B 文档 | 403 |
| ADMIN 读取 KB-B 文档 | 200 |

直接使用 documentId 的详情、状态、删除、重试都经过 `DocumentService.requireDocument` + `KnowledgeAccessService.requireReadable`，没有绕过。

---

## 7. RAG ACL 测试结果

实际 SQL：

```text
WHERE c.tenant_id = :tenantId
  AND c.knowledge_base_id IN (:kbIds)
  AND d.status = 'COMPLETED'
  AND kb.status = 'READY'
```

`kbIds` 来自：

```text
tenant_id 范围内
+ KnowledgeAccessService.canRead(actor, kb)
```

测试：

| 场景 | 结果 |
| --- | --- |
| A 不传 kbIds | citations 仅 ALL/A/AB |
| B 不传 kbIds | citations 仅 ALL/B/AB |
| C 不传 kbIds | citations 仅 ALL |
| A 传入 KB-B | 403 |
| A 传入空数组 | 400 |
| API Key 双 scope | citations 仅 ALL |
| A 直接指定其他租户 KB | 403 |
| citations knowledgeBaseId | 存在且正确 |
| citations 不出现 B 文档 | ✅ |

SSE `citations` 事件已验证：

```text
knowledgeBaseId
docId
docName
kbName
page
snippet
```

---

## 8. API Key ACL 测试结果

API Key Actor：

```text
TenantRole.MEMBER
departmentId = null
```

测试结果：

| 场景 | 结果 |
| --- | --- |
| knowledge:read Key 列表 | 仅 ALL |
| Key 读取 KB-A | 403 |
| Key 读取 KB-B | 403 |
| Key 读取 KB-AB | 403 |
| Key 读取 KB-A 文档 | 403 |
| Key Chat 双 scope | citations 仅 ALL |
| 仅 knowledge:read 调 Chat | 403 |
| 仅 chat:use 读知识库 | 403 |
| 伪造 X-Tenant-Id | 403 |

API Key 没有继承创建者 OWNER/ADMIN 或部门权限。

---

## 9. 多租户隔离测试结果

| 场景 | 结果 |
| --- | --- |
| 两租户同名部门 “Department A” | 不混淆 |
| 两租户同名知识库 “ACL KB A” | 不混淆 |
| A 用户请求乙租户 KB | 404 |
| A 用户请求乙租户文档 | 404 |
| A 用户 Chat 指定乙租户 KB | 403 |
| 乙租户 API Key 带甲租户 Header | 403 |
| SQL 同时限制 tenant_id | ✅ |
| 引用不出现乙租户数据 | ✅ |

数据库查询均带 `tenant_id`，`knowledge_base_department` 的 `exists` 也同时限制 `tenant_id`。

---

## 10. 数据库迁移

**未新增迁移。**

原因：

- 部门/成员/知识库关联字段已存在；
- 本次只补测试与两个最小修复；
- 不修改 V1–V4；
- 不修改历史数据。

---

## 11. 测试结果

```text
mvn test
Tests run: 131, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS

mvn package
BUILD SUCCESS
```

新增测试：

```text
DepartmentAclSecurityIntegrationTest（5 tests）
```

测试数据：

- 2 个租户；
- 3 个部门；
- 6 个用户；
- 4 个知识库；
- 4 份文档；
- ALL / A / B / AB 可见性组合；
- 真实 pgvector/本地 embedding；
- 真实 SSE citations。

前端：

```text
pnpm type-check  ✅
pnpm build       ✅
```

---

## 12. 遗留风险

1. **跨租户 Chat kbId 使用 403，而知识库/文档详情跨租户使用 404**
   - 当前行为安全，不泄露数据，但状态码语义不完全一致；
   - 未在本阶段改变，避免影响既有行为。

2. 文档没有下载接口，因此下载链路本次未测试。

3. `KnowledgeBaseService.list` 在内存中过滤可读知识库；数据量大时有性能风险。

4. 未新增真实浏览器部门 E2E；本次以真实 PostgreSQL + MockMvc + SSE 集成测试为主。

5. `CitationVO` 历史消息的 `kbName` 仍为空字符串，本次只补了 `knowledgeBaseId`。

---

## 13. 最终结论

Phase 7.4.3 完成。

```text
知识库 ACL          ✅
文档 ACL            ✅
RAG ACL             ✅
SSE citations ACL   ✅
API Key 部门边界     ✅
同名部门多租户隔离   ✅
131 tests / package / frontend build ✅
```

可以进入 Phase 7.4.4 安全回归与文档收尾。
