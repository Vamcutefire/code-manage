#!/usr/bin/env node

/**
 * 统一编排脚本：一键执行从基础索引到 AI 知识文件的完整构建流程。
 *
 * 用法:
 *   node tools/build-all.js /path/to/project [--with-llm] [--eval]
 *
 * 执行步骤:
 *   1. init-ai-knowledge    → 初始化 .ai-knowledge 目录（glossary/overrides/corrections/eval_queries）
 *   2. generate-intent-dict → 生成 intent_dict.json（规则版，可选 LLM 增强）
 *   3. build-semantic-documents → 生成 semantic_documents.json
 *   4. eval-semantic-recall → 运行召回评测（可选，--eval）
 *
 * 前提条件:
 *   - 已通过 IDEA 插件导出 code_index.json / system_index.json / knowledge_graph.json / intent_seed.json
 *   - 如需 LLM 增强，设置 OPENAI_API_KEY 和 OPENAI_BASE_URL 环境变量
 */

const fs = require('fs');
const path = require('path');
const { execSync } = require('child_process');

function main() {
  const projectDir = process.argv[2] ? path.resolve(process.argv[2]) : process.cwd();
  const withLlm = process.argv.includes('--with-llm');
  const doEval = process.argv.includes('--eval');
  const toolsDir = path.join(__dirname);

  console.log('=== 开始全量构建 AI 知识文件 ===');
  console.log(`项目目录: ${projectDir}`);
  console.log(`LLM 增强: ${withLlm ? '是' : '否'}`);
  console.log(`召回评测: ${doEval ? '是' : '否'}`);
  console.log('');

  // 检查前提文件
  const requiredFiles = ['code_index.json', 'system_index.json', 'knowledge_graph.json', 'intent_seed.json'];
  for (const file of requiredFiles) {
    if (!fs.existsSync(path.join(projectDir, file))) {
      console.error(`❌ 缺少必要文件: ${file}`);
      console.error('   请先在 IDEA 中运行 Tools → Export Code Index 导出基础索引');
      process.exit(1);
    }
  }
  console.log('✅ 基础索引文件检查通过');

  // Step 1: init-ai-knowledge
  console.log('\n--- Step 1/3: 初始化 AI 知识目录 ---');
  try {
    execSync(`node ${path.join(toolsDir, 'init-ai-knowledge.js')} ${projectDir}`, { stdio: 'inherit' });
    console.log('✅ init-ai-knowledge 完成');
  } catch (e) {
    console.error('❌ init-ai-knowledge 失败:', e.message);
    process.exit(1);
  }

  // Step 2: generate-intent-dict
  console.log('\n--- Step 2/3: 生成意图词典 ---');
  try {
    const cmd = withLlm
      ? `node ${path.join(toolsDir, 'generate-intent-dict.js')} ${projectDir} --with-llm`
      : `node ${path.join(toolsDir, 'generate-intent-dict.js')} ${projectDir}`;
    execSync(cmd, { stdio: 'inherit' });
    console.log('✅ generate-intent-dict 完成');
  } catch (e) {
    console.error('❌ generate-intent-dict 失败:', e.message);
    process.exit(1);
  }

  // Step 3: build-semantic-documents
  console.log('\n--- Step 3/3: 生成语义文档 ---');
  try {
    execSync(`node ${path.join(toolsDir, 'build-semantic-documents.js')} ${projectDir}`, { stdio: 'inherit' });
    console.log('✅ build-semantic-documents 完成');
  } catch (e) {
    console.error('❌ build-semantic-documents 失败:', e.message);
    process.exit(1);
  }

  // Step 4 (可选): eval-semantic-recall
  if (doEval) {
    console.log('\n--- 附加: 召回评测 ---');
    try {
      execSync(`node ${path.join(toolsDir, 'eval-semantic-recall.js')} ${projectDir}`, { stdio: 'inherit' });
      console.log('✅ 召回评测完成');
    } catch (e) {
      console.warn('⚠️ 召回评测失败（不影响构建）:', e.message);
    }
  }

  // 汇总
  console.log('\n=== 构建完成 ===');
  const knowledgeDir = path.join(projectDir, '.ai-knowledge');
  const generatedFiles = [
    path.join(projectDir, 'intent_dict.json'),
    path.join(knowledgeDir, 'intent_dict.generated.json'),
    path.join(knowledgeDir, 'business_glossary.json'),
    path.join(knowledgeDir, 'semantic_documents.json'),
    path.join(knowledgeDir, 'system_profile.json'),
    path.join(knowledgeDir, 'semantic_overrides.json'),
    path.join(knowledgeDir, 'human_corrections.json'),
    path.join(knowledgeDir, 'recall_eval_queries.json')
  ];
  console.log('生成的文件:');
  for (const file of generatedFiles) {
    if (fs.existsSync(file)) {
      const size = (fs.statSync(file).size / 1024).toFixed(1);
      console.log(`  ✅ ${path.relative(projectDir, file)} (${size} KB)`);
    }
  }
  console.log('\n下一步: 在 tuniu-jira 中调用 /api/km/import 导入这些文件');
}

main();
