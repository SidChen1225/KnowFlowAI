<script setup lang="ts">
import { Cpu, Layers3, Quote, ShieldCheck, Sparkles } from 'lucide-vue-next'
</script>

<template>
  <aside class="auth-brand-panel">
    <div class="auth-grid-bg" />
    <div class="auth-glow" />

    <div class="auth-brand-top">
      <div class="auth-logo">
        <Sparkles :size="19" />
      </div>
      <div class="auth-brand-name">
        <span>KnowFlow AI</span>
        <span class="auth-preview-badge">v1.0 研发预览版</span>
      </div>
    </div>

    <div class="auth-brand-content">
      <div class="auth-pill">
        <span class="auth-live-dot" />
        多租户 RAG 知识检索引擎 · pgvector + Rerank 架构
      </div>

      <h1>让企业知识<br />真正被 AI 理解</h1>
      <p class="auth-lead">
        沉淀散落在 PDF、Word、制度规范与研发文档中的组织智慧。基于租户级
        <code>tenant_id</code> 严格隔离、7 阶段异步向量化流水线与原文引用溯源，构建可信赖的企业内部知识中枢。
      </p>

      <div class="auth-feature-grid">
        <div class="auth-feature">
          <div class="auth-feature-title blue">
            <Layers3 :size="13" /> 模型职责解耦
          </div>
          <p>Embedding / Rerank / LLM 独立配置与向量维度锁定</p>
        </div>
        <div class="auth-feature">
          <div class="auth-feature-title green">
            <ShieldCheck :size="13" /> 租户与权限双重校验
          </div>
          <p>SQL 层强制注入 tenant_id 与知识库 ACL 过滤</p>
        </div>
        <div class="auth-feature">
          <div class="auth-feature-title indigo">
            <Cpu :size="13" /> 七阶段入库流水线
          </div>
          <p>上传、解析、切片、Embedding、入库全程可追踪</p>
        </div>
        <div class="auth-feature">
          <div class="auth-feature-title amber">
            <Quote :size="13" /> 可追溯引用来源
          </div>
          <p>回答绑定原文页码、向量得分与 Rerank 精排结果</p>
        </div>
      </div>
    </div>

    <div class="auth-brand-footer">
      <span>© 2026 KnowFlow AI · 内部架构与产品原型 v1.0</span>
      <span>私有化部署 / 多租户 SaaS 架构</span>
    </div>
  </aside>
</template>
