# Phase 2 / Phase 3 Postman 集合

文件：

```text
docs/postman/KnowFlow-AI-Phase2.postman_collection.json
docs/postman/KnowFlow-AI-Phase3.postman_collection.json
```

Phase 3 集合先执行 `Auth → Login`，再执行：
`Knowledge Bases → Create`、`Documents → Upload`、`Document status` 轮询。
上传文件路径通过 `filePath` 变量设置。

Phase 4 集合：

```text
docs/postman/KnowFlow-AI-Phase4.postman_collection.json
```

先执行 `Auth → Login`，设置 `kbId`，再 `Conversations → Create`，
最后执行 `RAG Stream → Stream chat (SSE)`。Postman 可查看 SSE 原始响应；
SSE 事件为 `meta / token / citations / done / error`。

Phase 5 集合：

```text
docs/postman/KnowFlow-AI-Phase5.postman_collection.json
```

先 `Auth → Login`，设置 `kbId`，执行 `Applications → Create` 和
`Publish`，再执行 `Usage → Usage stats 7d`。

Phase 6 集合：

```text
docs/postman/KnowFlow-AI-Phase6.postman_collection.json
```

先 `Auth → Register` 或 `Login`，再执行 `Dashboard → Dashboard stats`、
`Settings → Get models / Update models`、`Settings → Create API key`。

Phase 7.1 集合：

```text
docs/postman/KnowFlow-AI-Phase7.1.postman_collection.json
```

先 `Auth → Login`，执行 `API Key → Create API key` 后，可直接用
`Bearer {{apiKey}}` 调 `Get KB with API key`，并验证无效 Key 与租户伪造。

导入 Postman 后，先确认集合变量：

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `baseUrl` | `http://localhost:8080/api/v1` | 后端地址 |
| `username` | `phase2_user` | 注册用户名，3–32 位字母/数字/下划线 |
| `email` | `phase2_user@example.com` | 注册/登录邮箱 |
| `password` | `ChangeMe123` | 密码，8–64 位且含字母和数字 |
| `targetEmail` | `invitee@example.com` | 被邀请人邮箱 |
| `targetRole` | `MEMBER` | 邀请/角色修改目标 |
| `tenantId` | 空 | 注册/登录后自动写入 |
| `accessToken` | 空 | 注册/登录/刷新后自动写入 |
| `refreshToken` | 空 | 注册/登录/刷新后自动写入 |

## 建议执行顺序

1. `Auth → Register` 或 `Auth → Login`
2. `Tenants → List my workspaces` / `Create workspace`
3. `Tenants → Current workspace`
4. `Members → List members`
5. `Invitations → Create invitation`
6. 以被邀请人登录后执行 `Invitations → Accept invitation (run as invitee)`
7. `Departments → Create department`

注册和登录请求的测试脚本会自动保存 Token 与首个 `tenantId`。

## 注意

- 所有租户接口都要带 `X-Tenant-Id`；集合已为对应请求配置。
- `Accept invitation` 不使用 `X-Tenant-Id`，但必须用被邀请人账号登录。
- 开发环境创建邀请会返回 `invitationToken`，测试脚本自动保存；生产默认不返回。
- `memberId` 由成员列表保存为第一个成员；要修改/移除特定成员时手动改为目标 ID。
- `POST /tenants/switch` 的 body 使用 `{{tenantId}}`，确保变量是纯数字。
- 删除类请求会真实修改数据，建议使用测试库或专用账号。
