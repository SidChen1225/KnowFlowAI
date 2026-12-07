# Phase 2 — 阶段 7 实施报告

> 日期：2026-12-05  
> 范围：邀请创建/列表/接受/取消、邀请 Token 哈希与过期、部门列表/创建  
> 状态：已完成，67 个测试、打包和真实 HTTP 验证通过  
> 不包含：邮件发送、部门修改/删除、邀请重发（阶段 8 及后续）

---

## 1. 新增接口

### 邀请

| 方法 | 路径 | 权限/说明 |
| --- | --- | --- |
| POST | `/api/v1/tenants/members/invitations` | `member:invite`，需 X-Tenant-Id |
| GET | `/api/v1/tenants/members/invitations` | `member:invite`，需 X-Tenant-Id |
| POST | `/api/v1/tenants/members/invitations/accept` | 登录用户 + 邀请 Token，无需 X-Tenant-Id |
| DELETE | `/api/v1/tenants/members/invitations/{invitationId}` | `member:invite`，需 X-Tenant-Id |

### 部门

| 方法 | 路径 | 权限 |
| --- | --- | --- |
| GET | `/api/v1/tenants/departments` | `department:read` |
| POST | `/api/v1/tenants/departments` | `department:create` |

---

## 2. 邀请规则

- 仅 OWNER/ADMIN 可管理邀请；
- OWNER 可邀请 ADMIN/KM/MEMBER；
- ADMIN 只能邀请 KM/MEMBER；
- 不允许邀请 OWNER；
- 同一租户、同一邮箱只允许一个 PENDING 邀请（V3 部分唯一索引 + Service 预检查）；
- 已过期 PENDING 会先标记 EXPIRED，再允许重新邀请；
- 邀请 Token 使用 48 字节安全随机数，仅保存 SHA-256；
- 默认 72 小时过期；
- 接受时校验：Token、状态、过期、当前账号邮箱、企业状态、是否已是成员；
- 接受后写 `sys_tenant_member`，并将邀请置为 ACCEPTED；
- 取消只允许 PENDING，置为 REVOKED。

### Token 暴露

本阶段没有邮件服务，开发/测试环境通过：

```yaml
knowflow:
  invitation:
    expose-token: true
```

在创建邀请响应中返回一次 `invitationToken`。生产默认 `false`，列表接口永远不返回 Token。

---

## 3. 部门规则

- 所有成员可读部门；
- OWNER/ADMIN 可创建部门；
- 父部门必须属于当前租户且 ACTIVE；
- 同租户部门名称大小写不敏感唯一；
- 支持 parentId、sortOrder；
- 本阶段只提供列表与创建，不提供修改/删除。

---

## 4. 新增/修改文件

新增：

```text
knowflow-server/src/main/java/com/knowflow/member/dto/InvitationCreateRequest.java
knowflow-server/src/main/java/com/knowflow/member/dto/InvitationAcceptRequest.java
knowflow-server/src/main/java/com/knowflow/member/vo/InvitationVO.java
knowflow-server/src/main/java/com/knowflow/member/service/InvitationService.java
knowflow-server/src/main/java/com/knowflow/member/controller/InvitationController.java

knowflow-server/src/main/java/com/knowflow/tenant/dto/CreateDepartmentRequest.java
knowflow-server/src/main/java/com/knowflow/tenant/vo/DepartmentVO.java
knowflow-server/src/main/java/com/knowflow/tenant/service/DepartmentService.java
knowflow-server/src/main/java/com/knowflow/tenant/controller/DepartmentController.java

knowflow-server/src/test/java/com/knowflow/member/InvitationIntegrationTest.java
knowflow-server/src/test/java/com/knowflow/tenant/DepartmentIntegrationTest.java
knowflow-server/docs/PHASE-02-STAGE-07.md
```

修改：

```text
knowflow-server/src/main/java/com/knowflow/common/config/KnowFlowProperties.java
knowflow-server/src/main/java/com/knowflow/common/security/SecurityPaths.java
knowflow-server/src/main/java/com/knowflow/tenant/enums/TenantRole.java
knowflow-server/src/main/java/com/knowflow/member/mapper/SysTenantInvitationMapper.java
knowflow-server/src/main/java/com/knowflow/tenant/mapper/SysDepartmentMapper.java
knowflow-server/src/main/resources/application.yml
knowflow-server/src/main/resources/application-dev.yml
knowflow-server/src/test/resources/application-test.yml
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
Tests run: 67, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

```text
mvn package
Tests run: 67, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

新增 8 个测试：

1. 创建邀请、列表、接受邀请并写入成员；
2. 重复接受返回 409；
3. 重复 PENDING 邀请 409；
4. ADMIN 不能邀请 ADMIN，OWNER 可以；
5. 过期邀请返回 422 并标记 EXPIRED；
6. 邮箱不匹配 403；
7. 取消邀请后接受 409；
8. 部门创建/列表、成员只读、重名 409、缺少 Header 403。

原有 59 个认证、Refresh、Tenant、成员/RBAC、V3 测试全部保持通过。

---

## 6. 实际 HTTP 验证

真实 jar + 开发库（dev 返回一次邀请 Token）：

```text
invite=200 id=1 tokenLen=64 status=PENDING
inviteList=200 count=1 status=PENDING tokenField=False
accept=200 role=MEMBER userId=10
reaccept=409 {"code":409,"message":"邀请已被使用或撤销","data":null}
members=200 count=2
deptRoot=200 id=1 status=ACTIVE
deptChild=200 parent=1
deptList=200 count=2
memberDeptList=200 count=2
memberCreateDept=403 {"code":403,"message":"无权执行该操作","data":null}
duplicateDept=409 {"code":409,"message":"部门名称已存在","data":null}
```

验证完成后已删除 smoke 用户、企业、成员、邀请、部门和 Refresh Token，
开发库相关表恢复 0 行。后端进程已停止，Docker 基础设施保持运行。

---

## 7. 已知问题与边界

1. 未接入邮件服务；邀请 Token 仅开发/测试环境通过响应返回。
2. 生产环境创建邀请后暂时没有投递渠道，需要后续接入邮件/SMS。
3. 邀请创建时未检查目标邮箱是否已经是本企业成员；接受时会返回 409。
4. 部门只有列表/创建，无修改、删除、排序调整接口。
5. 邀请没有重发接口；可取消后重新创建。
6. 邀请和部门操作没有独立审计日志。
7. 未增加邀请创建速率限制。

---

## 8. 下一步（阶段 8）

- 全量测试与打包；
- Swagger/OpenAPI 校验；
- Postman 集合；
- 前后端接口对接；
- 文档、README、阶段总结；
- 安全与租户隔离复查。
