# 实现计划索引

## 项目概述

**项目名称：** Jira技术支持单自动化处理系统

**设计文档：** [docs/superpowers/specs/2026-05-27-jira-tech-support-design.md](../docs/superpowers/specs/2026-05-27-jira-tech-support-design.md)

---

## 实现计划列表

| 阶段 | 计划文件 | 主要内容 | 预计工时 |
|------|---------|---------|---------|
| Phase 1 | [phase1-basic-framework.md](2026-05-27-phase1-basic-framework.md) | 基础框架搭建（Maven配置、实体类、Repository、配置文件） | 2-3小时 |
| Phase 2 | [phase2-authentication.md](2026-05-27-phase2-authentication.md) | 认证与用户模块（JWT、Security、用户管理API） | 2-3小时 |
| Phase 3 | [phase3-chat-intent.md](2026-05-27-phase3-chat-intent.md) | 对话与意图识别（流式SSE、意图分析） | 3-4小时 |
| Phase 4 | [phase4-jira-integration.md](2026-05-27-phase4-jira-integration.md) | Jira集成（REST API、获取内容、添加评论） | 2-3小时 |
| Phase 5 | [phase5-bitbucket-integration.md](2026-05-27-phase5-bitbucket-integration.md) | Bitbucket代码仓库（读取文件、搜索代码） | 2-3小时 |
| Phase 6 | [phase6-knowledge-module.md](2026-05-27-phase6-knowledge-module.md) | 知识库模块（Milvus、RAG检索、文档解析） | 3-4小时 |
| Phase 7 | [phase7-task-graph.md](2026-05-27-phase7-task-graph.md) | 任务图编排（DAG执行、并发、人工确认） | 3-4小时 |
| Phase 8 | [phase8-frontend.md](2026-05-27-phase8-frontend.md) | 前端界面（聊天界面、方案展示、知识库管理） | 2-3小时 |

---

## 执行顺序

建议按阶段顺序执行，每个阶段完成后进行验证再进入下一阶段：

```
Phase 1 → Phase 2 → Phase 3 → Phase 4 → Phase 5 → Phase 6 → Phase 7 → Phase 8
```

---

## 阶段依赖关系

- **Phase 1** → 无依赖，基础框架
- **Phase 2** → 依赖 Phase 1（实体类）
- **Phase 3** → 依赖 Phase 1、Phase 2（用户认证）
- **Phase 4** → 依赖 Phase 1（实体类）
- **Phase 5** → 依赖 Phase 1（实体类）
- **Phase 6** → 依赖 Phase 1、Phase 3（ChatService）
- **Phase 7** → 依赖 Phase 1、Phase 4、Phase 5、Phase 6（所有工具）
- **Phase 8** → 依赖所有前序阶段（完整后端API）

---

## 验收标准总览

完成所有阶段后，系统应具备：

1. ✅ 用户可登录认证
2. ✅ 用户可创建会话并发送消息
3. ✅ 系统自动识别Jira单号、代码仓库地址、操作名称
4. ✅ 系统可获取Jira单内容
5. ✅ 系统可访问Bitbucket代码仓库
6. ✅ 系统可检索知识库和操作流程
7. ✅ **流程匹配：精确匹配operation_name + 向量相似度fallback**
8. ✅ **参数解析：从jira_attachment、current_user、step_output提取参数**
9. ✅ 系统可生成解决方案（任务图）
10. ✅ 用户可勾选步骤并确认执行
11. ✅ 系统自动执行已选步骤
12. ✅ 执行结果回写Jira并打标签

---

## 执行方式

每个计划文件顶部标注了执行方式：

> **REQUIRED SUB-SKILL:** Use `superpowers:subagent-driven-development` (recommended) or `superpowers:executing-plans`

**推荐使用 Subagent-Driven Development：**
- 每个任务分配独立的Subagent执行
- 任务间可并行
- 主进程监督和审查

---

## 开始执行

准备好后，从 Phase 1 开始执行：

```
使用技能: superpowers:subagent-driven-development
执行计划: plans/2026-05-27-phase1-basic-framework.md
```