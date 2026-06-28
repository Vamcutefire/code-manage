#!/usr/bin/env node

/**
 * LLM 增强意图词典生成脚本（优化版）
 *
 * 优化点:
 *  1. 丰富输入: 合并 intent_seed + semantic_documents + business_glossary
 *  2. 分阶段生成: Stage1 意图分类 → Stage2 同义词扩展 → Stage3 关联补充
 *  3. 调用链辅助聚类: 先用 knowledge_graph 找共享 callee 的 endpoint 组，再组内聚类
 *  4. 失败重试: 3 次重试 + 单条降级 + 增量跳过
 *  5. questionExamples 反向增强: 从问题示例提取业务关键词
 *  6. glossary 联动: 已确认词汇自动补充到 keywords
 *
 * 用法:
 *   OPENAI_API_KEY=sk-xxx \
 *   OPENAI_BASE_URL=https://openai.tuniu.com \
 *   INTENT_LLM_MODEL=deepseek-v4-flash \
 *   node tools/generate-intent-dict-llm.js /path/to/project
 *
 * 可选环境变量:
 *   INTENT_BATCH_SIZE     (默认 5)
 *   INTENT_MAX_ENTRIES    (默认 0=全部)
 *   INTENT_SKIP_EXISTING  (默认 1=跳过已生成，0=全量重新生成)
 */

const fs = require('fs');
const path = require('path');
const https = require('https');
const http = require('http');
const { URL } = require('url');

// ============ 配置 ============
const API_KEY = process.env.OPENAI_API_KEY;
const BASE_URL = process.env.OPENAI_BASE_URL || 'https://openai.tuniu.com';
const MODEL = process.env.INTENT_LLM_MODEL || 'deepseek-v4-flash';
const BATCH_SIZE = parseInt(process.env.INTENT_BATCH_SIZE || '5', 10);
const MAX_ENTRIES = parseInt(process.env.INTENT_MAX_ENTRIES || '0', 10);
const SKIP_EXISTING = process.env.INTENT_SKIP_EXISTING !== '0';
const REQUEST_TIMEOUT_MS = 180000;
const MAX_RETRY = 3;
const RETRY_DELAY_MS = 3000;

if (!API_KEY) {
  console.error('错误: 请设置 OPENAI_API_KEY 环境变量');
  process.exit(1);
}

// ============ 主流程 ============
async function main() {
  const projectDir = process.argv[2] ? path.resolve(process.argv[2]) : process.cwd();
  const knowledgeDir = path.join(projectDir, '.ai-knowledge');

  // 加载所有输入
  const seed = readJson(path.join(projectDir, 'intent_seed.json'));
  const semanticDocs = readJsonIfExists(path.join(knowledgeDir, 'semantic_documents.json'));
  const glossary = readJsonIfExists(path.join(knowledgeDir, 'business_glossary.json'));
  const graph = readJsonIfExists(path.join(projectDir, 'knowledge_graph.json'));

  let entries = (seed.entries || []).filter(e => e && e.methodLabel);
  if (MAX_ENTRIES > 0) entries = entries.slice(0, MAX_ENTRIES);

  console.log(`[准备] 读取数据:`);
  console.log(`  intent_seed: ${entries.length} 条 entry`);
  console.log(`  semantic_documents: ${semanticDocs ? (semanticDocs.documents || []).length : 0} 个文档`);
  console.log(`  business_glossary: ${glossary ? (glossary.terms || []).length : 0} 个词汇`);
  console.log(`  knowledge_graph: ${graph ? (graph.edges || []).length : 0} 条边`);

  // 构建索引
  const semDocIndex = buildSemanticDocIndex(semanticDocs);
  const glossaryMap = buildGlossaryMap(glossary);
  const calleeGroups = buildCalleeGroups(graph);  // 共享 callee 的 endpoint 组
  console.log(`  调用链聚类组: ${calleeGroups.length} 个`);

  // 增量: 跳过已生成
  const outputPath = path.join(knowledgeDir, 'intent_dict.llm.json');
  let existing = [];
  if (SKIP_EXISTING && fs.existsSync(outputPath)) {
    const old = readJsonIfExists(outputPath);
    existing = normalizeExternal(old);
    console.log(`  已存在 LLM 结果: ${existing.length} 条（增量跳过）`);
  }

  const existingMethods = new Set();
  for (const intent of existing) {
    for (const ep of (intent.entryPoints || [])) {
      if (ep.methodLabel) existingMethods.add(ep.methodLabel);
    }
  }

  // 过滤需要处理的 entry
  let toProcess = entries.filter(e => !existingMethods.has(e.methodLabel));
  console.log(`  待处理: ${toProcess.length} 条 (跳过 ${entries.length - toProcess.length} 条已存在)`);

  if (toProcess.length === 0) {
    console.log('\n所有 entry 已处理，跳过增强阶段');
  } else {
    // Stage 1+2+3: 分阶段增强
    console.log(`\n[Stage 1-3] LLM 增强 (每批 ${BATCH_SIZE} 条, 共 ${Math.ceil(toProcess.length / BATCH_SIZE)} 批)...`);
    const newIntents = await enhanceAll(toProcess, semDocIndex, glossaryMap);
    existing = [...existing, ...newIntents];
  }

  // Stage 4: 聚类生成 business 级意图
  console.log('\n[Stage 4] 聚类生成 business 级意图...');
  const businessIntents = await clusterBusinessIntents(existing, calleeGroups, semDocIndex);
  console.log(`  ✓ ${businessIntents.length} 条 business 级意图`);

  // Stage 5: glossary 联动 + questionExamples 反向增强
  console.log('\n[Stage 5] glossary 联动 + questionExamples 反向增强...');
  const finalIntents = postEnhance([...existing, ...businessIntents], semDocIndex, glossaryMap);

  // 输出
  const output = {
    schemaVersion: '1.0',
    generatedAt: new Date().toISOString(),
    source: 'llm-generated',
    model: MODEL,
    optimizations: ['enriched-input', 'staged-generation', 'callchain-clustering', 'retry', 'question-examples', 'glossary-linkage'],
    summary: summarize(finalIntents),
    intents: finalIntents
  };

  fs.writeFileSync(outputPath, `${JSON.stringify(output, null, 2)}\n`);
  console.log(`\n完成! 输出: ${outputPath}`);
  console.log(`统计: ${JSON.stringify(output.summary, null, 2)}`);
}

// ============ Stage 1-3: 分阶段增强 ============

async function enhanceAll(entries, semDocIndex, glossaryMap) {
  const batches = chunk(entries, BATCH_SIZE);
  const results = [];

  for (let i = 0; i < batches.length; i++) {
    process.stdout.write(`  批次 ${i + 1}/${batches.length}... `);
    try {
      const batchResult = await enhanceBatchWithRetry(batches[i], semDocIndex, glossaryMap);
      results.push(...batchResult);
      console.log(`✓ ${batchResult.length} 条`);
    } catch (e) {
      console.log(`✗ 最终失败: ${e.message}`);
      for (const entry of batches[i]) {
        results.push(ruleFallback(entry, semDocIndex, glossaryMap));
      }
    }
    if (i < batches.length - 1) await sleep(500);
  }
  return results;
}

async function enhanceBatchWithRetry(entries, semDocIndex, glossaryMap) {
  let lastError;
  for (let attempt = 1; attempt <= MAX_RETRY; attempt++) {
    try {
      return await enhanceBatch(entries, semDocIndex, glossaryMap);
    } catch (e) {
      lastError = e;
      if (attempt < MAX_RETRY) {
        process.stdout.write(`重试${attempt}... `);
        await sleep(RETRY_DELAY_MS);
      }
    }
  }
  // 全部重试失败，降级为单条处理
  process.stdout.write(`降级单条... `);
  const singleResults = [];
  for (const entry of entries) {
    try {
      const single = await enhanceBatch([entry], semDocIndex, glossaryMap);
      singleResults.push(...single);
    } catch (e) {
      singleResults.push(ruleFallback(entry, semDocIndex, glossaryMap));
    }
  }
  return singleResults;
}

async function enhanceBatch(entries, semDocIndex, glossaryMap) {
  // 构建丰富输入
  const enrichedInputs = entries.map(entry => enrichEntry(entry, semDocIndex, glossaryMap));
  const prompt = buildEnhancePrompt(enrichedInputs);
  const response = await callLLM(prompt);
  const parsed = parseJsonArray(response);

  if (!Array.isArray(parsed)) throw new Error('LLM 返回非 JSON 数组');

  const results = [];
  for (let i = 0; i < entries.length; i++) {
    const entry = entries[i];
    const enriched = enrichedInputs[i];
    const llmResult = parsed[i] || {};
    const intent = buildIntentFromLLM(entry, enriched, llmResult, glossaryMap);
    if (intent) results.push(intent);
  }
  return results;
}

/** 合并 intent_seed + semantic_documents + glossary 的信息 */
function enrichEntry(entry, semDocIndex, glossaryMap) {
  const enriched = {
    methodLabel: entry.methodLabel,
    endpoint: entry.endpoint,
    httpMethod: entry.httpMethod,
    entryType: entry.entryType,
    javadoc: cleanText(entry.javadoc),
    parameterTypes: (entry.parameterTypes || []).map(shortenType),
    returnType: shortenType(entry.returnType),
    calledMethods: (entry.calledMethods || []).slice(0, 5).map(shortenType),
    relatedTables: entry.relatedTables || [],
    relatedConfigs: entry.relatedConfigs || [],
    tokenHints: entry.tokenHints || [],
    // 从注解提取业务描述
    businessDesc: extractTSPDescription(entry.annotations),
    // 从 semantic_documents 补充
    semBusinessTerms: [],
    semQuestionExamples: [],
    semIntentTags: [],
    semRiskSignals: [],
  };

  // 查找该 entry 对应的语义文档
  const semDocs = findSemanticDocs(entry, semDocIndex);
  for (const doc of semDocs) {
    // 过滤掉"待人工确认"的占位文本
    const cleanBusinessTerms = (doc.businessTerms || []).filter(t =>
      !t.includes('待人工确认') && !t.includes('业务含义')
    );
    enriched.semBusinessTerms.push(...cleanBusinessTerms);
    enriched.semQuestionExamples.push(...(doc.questionExamples || []));
    enriched.semIntentTags.push(...(doc.intentTags || []));
    enriched.semRiskSignals.push(...(doc.riskSignals || []));
  }
  enriched.semBusinessTerms = unique(enriched.semBusinessTerms).slice(0, 8);
  enriched.semQuestionExamples = unique(enriched.semQuestionExamples).slice(0, 4);
  enriched.semIntentTags = unique(enriched.semIntentTags);
  enriched.semRiskSignals = unique(enriched.semRiskSignals);

  return enriched;
}

function buildEnhancePrompt(enrichedInputs) {
  const entrySummaries = enrichedInputs.map((e, i) => {
    const parts = [`[${i}]`];
    parts.push(`method: ${e.methodLabel}`);
    if (e.endpoint) parts.push(`endpoint: ${e.endpoint}`);
    if (e.entryType) parts.push(`type: ${e.entryType}`);
    if (e.businessDesc) parts.push(`业务描述: ${e.businessDesc}`);
    if (e.javadoc) parts.push(`javadoc: ${e.javadoc.slice(0, 80)}`);
    if (e.parameterTypes.length) parts.push(`params: ${e.parameterTypes.join(', ')}`);
    if (e.calledMethods.length) parts.push(`calls: ${e.calledMethods.join(', ')}`);
    if (e.relatedTables.length) parts.push(`tables: ${e.relatedTables.join(', ')}`);
    if (e.relatedConfigs.length) parts.push(`configs: ${e.relatedConfigs.join(', ')}`);
    if (e.semBusinessTerms.length) parts.push(`业务术语: ${e.semBusinessTerms.join(', ')}`);
    if (e.semRiskSignals.length) parts.push(`风险: ${e.semRiskSignals.join(', ')}`);
    return parts.join('\n    ');
  }).join('\n\n  ');

  return `你是航空票务系统的业务分析专家。请为以下代码入口生成中文业务意图。

【入口列表】
  ${entrySummaries}

【任务】
为每个入口生成：
1. intent: 中文业务意图名（如"余位查询""航班查询""库存同步"），简洁，不超过8字，不要带"接口"
2. intentType: QUERY/UPDATE/CREATE/DELETE/SYNC/NOTIFY/REFUND/PAYMENT/UNKNOWN
3. scope: "endpoint"(HTTP接口) 或 "internal"(内部方法)
4. synonyms: 3-6个同义词（中英文混合），包含业务术语和技术词汇
5. keywords: 5-10个关键词（中英文混合），用于检索匹配
6. confidence: 0-1（信息越充分越高）
7. evidence: 证据来源

【重要规则】
- intent 名要体现业务含义，不要用方法名直译
- 如果业务描述/javadoc 明确说了功能（如"余位查询"），直接用
- synonyms 要包含用户可能用的口语表达
- keywords 要包含中文业务词和英文技术词
- 只输出 JSON 数组，顺序与输入一致

【输出格式】
[
  {
    "intent": "余位查询",
    "intentType": "QUERY",
    "scope": "endpoint",
    "synonyms": ["座位查询", "舱位查询", "seat query", "avail query"],
    "keywords": ["余位", "座位", "舱位", "seat", "avail", "query"],
    "confidence": 0.85,
    "evidence": ["javadoc", "annotations", "businessTerms"]
  }
]`;
}

function buildIntentFromLLM(entry, enriched, llmResult, glossaryMap) {
  const intent = {
    intent: llmResult.intent || ruleFallbackName(entry),
    intentType: normalizeIntentType(llmResult.intentType),
    scope: llmResult.scope || (entry.entryType === 'endpoint' ? 'endpoint' : 'internal'),
    synonyms: unique((llmResult.synonyms || []).map(String)),
    keywords: unique((llmResult.keywords || []).map(String)),
    entryPoints: [{
      methodLabel: entry.methodLabel,
      endpoint: entry.endpoint || null,
      entryType: entry.entryType || 'service',
      role: entry.entryType === 'endpoint' ? '主入口' : '相关入口',
      confidence: typeof llmResult.confidence === 'number' ? clamp(llmResult.confidence, 0, 1) : 0.6,
      evidence: unique(llmResult.evidence || evidenceFor(entry, enriched))
    }],
    relatedTables: unique(entry.relatedTables || []),
    relatedConfigs: unique(entry.relatedConfigs || []),
    intentTags: enriched.semIntentTags || [],
    riskSignals: enriched.semRiskSignals || [],
    source: 'llm-generated',
    reviewStatus: 'unreviewed'
  };

  if (!intent.entryPoints[0].methodLabel) return null;
  if (!intent.intent || intent.intent.trim() === '') return null;
  return intent;
}

// ============ Stage 4: 调用链辅助聚类 ============

/** 从 knowledge_graph 找出共享 callee 的 endpoint 组 */
function buildCalleeGroups(graph) {
  if (!graph || !graph.edges) return [];

  // 找出所有 CALLS 边
  const callsEdges = graph.edges.filter(e => e.type === 'CALLS');
  // callee → callers
  const calleeToCallers = new Map();
  for (const edge of callsEdges) {
    if (!calleeToCallers.has(edge.to)) calleeToCallers.set(edge.to, new Set());
    calleeToCallers.get(edge.to).add(edge.from);
  }

  // 找出被多个 endpoint 调用的 callee（共享点）
  const groups = [];
  const usedEndpoints = new Set();
  for (const [callee, callers] of calleeToCallers) {
    const endpointCallers = Array.from(callers).filter(c => c.includes('Api#') || c.includes('Controller#'));
    if (endpointCallers.length >= 2) {
      const group = { sharedCallee: callee, endpoints: endpointCallers };
      groups.push(group);
      for (const ep of endpointCallers) usedEndpoints.add(ep);
    }
  }
  return groups;
}

async function clusterBusinessIntents(allIntents, calleeGroups, semDocIndex) {
  const endpointIntents = allIntents.filter(i => i.scope === 'endpoint');
  if (endpointIntents.length === 0) return [];

  // 方法 1: 基于调用链的预分组
  const preGroups = [];
  const grouped = new Set();

  for (const group of calleeGroups) {
    const members = [];
    for (const ep of group.endpoints) {
      const intent = endpointIntents.find(i =>
        i.entryPoints && i.entryPoints.some(p => p.methodLabel === ep)
      );
      if (intent && !grouped.has(intent.intent)) {
        members.push(intent);
        grouped.add(intent.intent);
      }
    }
    if (members.length >= 2) {
      preGroups.push({ sharedCallee: group.sharedCallee, members });
    }
  }

  // 方法 2: 剩余未分组的 endpoint，按 intent 名相似性分组
  const ungrouped = endpointIntents.filter(i => !grouped.has(i.intent));

  // LLM 聚类（只处理未分组的 + 确认预分组）
  const intentSummaries = [
    ...preGroups.map((g, idx) => {
      return `[预分组${idx}] 共享调用: ${shortenType(g.sharedCallee)}\n  成员: ${g.members.map(m => `${m.intent}(${m.entryPoints[0]?.endpoint || ''})`).join(', ')}`;
    }),
    ...ungrouped.map((i, idx) => {
      const ep = i.entryPoints[0] || {};
      return `[未分组${idx}] intent="${i.intent}" endpoint=${ep.endpoint || ''}`;
    })
  ].join('\n');

  const prompt = `你是业务分析专家。请把以下 endpoint 意图按业务语义聚类，合并成 business 级意图。

【意图列表】
${intentSummaries}

【规则】
1. 预分组可能需要合并或拆分，你可以调整
2. 未分组的可以独立成 business 意图，也可以和其他合并
3. business 意图名用中文，不超过6字
4. 列出包含的成员（预分组名或未分组序号）

【输出格式】
[
  {
    "intent": "余位查询",
    "intentType": "QUERY",
    "synonyms": ["座位查询", "舱位查询"],
    "keywords": ["余位", "座位", "seat"],
    "members": ["预分组0", "未分组3"],
    "confidence": 0.8
  }
]
只输出 JSON 数组。`;

  let clusters = [];
  try {
    const response = await callLLMWithRetry(prompt);
    clusters = parseJsonArray(response);
  } catch (e) {
    console.log(`  LLM 聚类失败，用预分组兜底: ${e.message}`);
  }

  const businessIntents = [];

  // 处理 LLM 聚类结果
  if (Array.isArray(clusters)) {
    for (const cluster of clusters) {
      const members = resolveClusterMembers(cluster.members, preGroups, ungrouped);
      if (members.length === 0) continue;
      businessIntents.push({
        intent: cluster.intent || members[0].intent,
        intentType: normalizeIntentType(cluster.intentType) || members[0].intentType,
        scope: 'business',
        synonyms: unique(cluster.synonyms || members.flatMap(m => m.synonyms || [])),
        keywords: unique(cluster.keywords || members.flatMap(m => m.keywords || [])),
        entryPoints: uniqueEntryPoints(members.flatMap(m => m.entryPoints || [])),
        relatedTables: unique(members.flatMap(m => m.relatedTables || [])),
        relatedConfigs: unique(members.flatMap(m => m.relatedConfigs || [])),
        intentTags: unique(members.flatMap(m => m.intentTags || [])),
        riskSignals: unique(members.flatMap(m => m.riskSignals || [])),
        source: 'llm-generated',
        reviewStatus: 'unreviewed'
      });
    }
  }

  // 兜底: 如果 LLM 聚类完全失败，用预分组
  if (businessIntents.length === 0 && preGroups.length > 0) {
    for (const g of preGroups) {
      businessIntents.push({
        intent: g.members[0].intent,
        intentType: g.members[0].intentType,
        scope: 'business',
        synonyms: unique(g.members.flatMap(m => m.synonyms || [])),
        keywords: unique(g.members.flatMap(m => m.keywords || [])),
        entryPoints: uniqueEntryPoints(g.members.flatMap(m => m.entryPoints || [])),
        relatedTables: unique(g.members.flatMap(m => m.relatedTables || [])),
        relatedConfigs: unique(g.members.flatMap(m => m.relatedConfigs || [])),
        source: 'rule-fallback',
        reviewStatus: 'unreviewed'
      });
    }
  }

  return businessIntents;
}

function resolveClusterMembers(memberRefs, preGroups, ungrouped) {
  const members = [];
  for (const ref of (memberRefs || [])) {
    if (typeof ref !== 'string') continue;
    if (ref.startsWith('预分组')) {
      const idx = parseInt(ref.replace('预分组', ''));
      if (preGroups[idx]) members.push(...preGroups[idx].members);
    } else if (ref.startsWith('未分组')) {
      const idx = parseInt(ref.replace('未分组', ''));
      if (ungrouped[idx]) members.push(ungrouped[idx]);
    }
  }
  return members;
}

// ============ Stage 5: 后增强（glossary + questionExamples）============

function postEnhance(intents, semDocIndex, glossaryMap) {
  for (const intent of intents) {
    // 1. glossary 联动: 如果 intent 的 keywords/synonyms 命中 glossary 里的 term，补充 aliases
    for (const [term, entry] of glossaryMap) {
      const allText = [...(intent.keywords || []), ...(intent.synonyms || []), intent.intent].join(' ').toLowerCase();
      if (allText.includes(term.toLowerCase()) && entry.confidence >= 0.5) {
        // 补充 aliases
        for (const alias of (entry.aliases || [])) {
          if (!intent.synonyms.includes(alias)) {
            intent.synonyms.push(alias);
          }
          if (!intent.keywords.includes(alias)) {
            intent.keywords.push(alias);
          }
        }
      }
    }

    // 2. questionExamples 反向增强: 从 entryPoints 的 methodLabel 查 semDocs，提取 questionExamples 里的业务词
    for (const ep of (intent.entryPoints || [])) {
      const semDocs = findSemanticDocs({ methodLabel: ep.methodLabel, endpoint: ep.endpoint }, semDocIndex);
      for (const doc of semDocs) {
        for (const q of (doc.questionExamples || [])) {
          // 从问题里提取业务词（去掉技术前缀如 "/query"）
          const businessWords = extractBusinessWords(q);
          for (const word of businessWords) {
            if (!intent.keywords.includes(word) && word.length >= 2) {
              intent.keywords.push(word);
            }
          }
        }
      }
    }

    // 去重 + 截断
    intent.synonyms = unique(intent.synonyms).slice(0, 8);
    intent.keywords = unique(intent.keywords).slice(0, 12);
  }
  return intents;
}

function extractBusinessWords(question) {
  // 去掉路径/方法名/技术词，保留中文业务词
  const cleaned = question
    .replace(/\/[A-Za-z0-9/]+/g, '')  // 去掉路径
    .replace(/[A-Z][a-zA-Z0-9]+/g, '') // 去掉驼峰标识
    .replace(/是哪里调用的|调用了哪些方法|涉及哪些配置和库表|有什么影响|响应时长太长|为什么慢|是否调用外部接口|是否涉及/g, '')
    .trim();
  // 提取中文词（2字以上）
  const matches = cleaned.match(/[一-龥]{2,}/g) || [];
  return matches;
}

// ============ 语义文档索引 ============

function buildSemanticDocIndex(semanticDocs) {
  const index = new Map(); // methodLabel → [docs]
  if (!semanticDocs || !semanticDocs.documents) return index;

  for (const doc of semanticDocs.documents) {
    // 从 docId 或 nodeId 提取 methodLabel
    const methodLabel = extractMethodLabel(doc);
    if (methodLabel) {
      if (!index.has(methodLabel)) index.set(methodLabel, []);
      index.get(methodLabel).push(doc);
    }
    // 也按 endpoint 索引
    if (doc.nodeType === 'Endpoint') {
      const endpoint = doc.title;
      if (!index.has(`__endpoint__${endpoint}`)) index.set(`__endpoint__${endpoint}`, []);
      index.get(`__endpoint__${endpoint}`).push(doc);
    }
  }
  return index;
}

function extractMethodLabel(doc) {
  const nodeId = doc.nodeId || '';
  // Endpoint:GET /query com.tuniu.avd.web.api.AvApi#query(...)
  // Method:com.tuniu.avd.web.api.AvApi#query(...)
  const methodMatch = nodeId.match(/([A-Za-z_][\w.]*#[A-Za-z_]\w*\([^)]*\))/);
  return methodMatch ? methodMatch[1] : null;
}

function findSemanticDocs(entry, semDocIndex) {
  const docs = [];
  // 按 methodLabel 查
  if (entry.methodLabel && semDocIndex.has(entry.methodLabel)) {
    docs.push(...semDocIndex.get(entry.methodLabel));
  }
  // 按 endpoint 查
  if (entry.endpoint) {
    const key = `__endpoint__${entry.endpoint}`;
    if (semDocIndex.has(key)) {
      docs.push(...semDocIndex.get(key));
    }
  }
  // 模糊匹配 methodLabel
  if (docs.length === 0 && entry.methodLabel) {
    for (const [key, val] of semDocIndex) {
      if (key.startsWith('__')) continue;
      if (key.includes(entry.methodLabel) || entry.methodLabel.includes(key)) {
        docs.push(...val);
        break;
      }
    }
  }
  return docs;
}

// ============ glossary ============

function buildGlossaryMap(glossary) {
  const map = new Map();
  if (!glossary || !glossary.terms) return map;
  for (const term of glossary.terms) {
    map.set(term.term, term);
  }
  return map;
}

// ============ LLM 调用 ============

async function callLLMWithRetry(prompt) {
  let lastError;
  for (let attempt = 1; attempt <= MAX_RETRY; attempt++) {
    try {
      return await callLLM(prompt);
    } catch (e) {
      lastError = e;
      if (attempt < MAX_RETRY) await sleep(RETRY_DELAY_MS);
    }
  }
  throw lastError;
}

function callLLM(prompt) {
  return new Promise((resolve, reject) => {
    const url = new URL(BASE_URL + '/v1/chat/completions');
    const body = JSON.stringify({
      model: MODEL,
      stream: false,
      messages: [{ role: 'user', content: prompt }]
    });

    const options = {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'Authorization': `Bearer ${API_KEY}`
      },
      timeout: REQUEST_TIMEOUT_MS
    };

    const lib = url.protocol === 'https:' ? https : http;
    const req = lib.request(url, options, (res) => {
      let data = '';
      res.on('data', chunk => data += chunk);
      res.on('end', () => {
        if (res.statusCode >= 400) {
          reject(new Error(`HTTP ${res.statusCode}: ${data.slice(0, 300)}`));
          return;
        }
        try {
          const json = JSON.parse(data);
          const content = json.choices?.[0]?.message?.content || '';
          resolve(content);
        } catch (e) {
          reject(new Error(`JSON 解析失败: ${e.message}`));
        }
      });
    });

    req.on('error', reject);
    req.on('timeout', () => { req.destroy(); reject(new Error('请求超时')); });
    req.write(body);
    req.end();
  });
}

// ============ 工具函数 ============

function extractTSPDescription(annotations) {
  if (!annotations) return null;
  for (const ann of annotations) {
    const descMatch = String(ann).match(/description\s*=\s*"([^"]+)"/);
    if (descMatch) return descMatch[1];
    const nameMatch = String(ann).match(/name\s*=\s*"([^"]+)"/);
    if (nameMatch) return nameMatch[1];
  }
  return null;
}

function shortenType(type) {
  if (!type) return '';
  const parts = String(type).split('.');
  return parts[parts.length - 1] || type;
}

function cleanText(value) {
  return String(value || '').replace(/\s+/g, ' ').trim();
}

function normalizeIntentType(type) {
  const valid = ['QUERY', 'UPDATE', 'CREATE', 'DELETE', 'SYNC', 'NOTIFY', 'REFUND', 'PAYMENT', 'UNKNOWN'];
  const upper = String(type || '').toUpperCase();
  return valid.includes(upper) ? upper : 'UNKNOWN';
}

function clamp(v, min, max) {
  return Math.max(min, Math.min(max, v));
}

function evidenceFor(entry, enriched) {
  const ev = [
    entry.endpoint ? 'endpoint' : null,
    entry.className ? 'className' : null,
    entry.methodName ? 'methodName' : null,
    cleanText(entry.javadoc) ? 'javadoc' : null,
    (entry.annotations || []).length ? 'annotations' : null,
    (entry.parameterTypes || []).length ? 'parameterTypes' : null,
    (entry.calledMethods || []).length ? 'calledMethods' : null,
    (entry.relatedTables || []).length ? 'relatedTables' : null,
    enriched.semBusinessTerms.length ? 'businessTerms' : null,
    enriched.semQuestionExamples.length ? 'questionExamples' : null
  ].filter(Boolean);
  return ev;
}

function ruleFallbackName(entry) {
  const jd = cleanText(entry.javadoc);
  if (jd) return jd.slice(0, 20);
  return entry.methodName || entry.methodLabel || 'unknown';
}

function ruleFallback(entry, semDocIndex, glossaryMap) {
  const enriched = enrichEntry(entry, semDocIndex, glossaryMap);
  return {
    intent: ruleFallbackName(entry),
    intentType: 'UNKNOWN',
    scope: entry.entryType === 'endpoint' ? 'endpoint' : 'internal',
    synonyms: [],
    keywords: unique([...(entry.tokenHints || []).slice(0, 8), ...enriched.semBusinessTerms.slice(0, 5)]),
    entryPoints: [{
      methodLabel: entry.methodLabel,
      endpoint: entry.endpoint || null,
      entryType: entry.entryType || 'service',
      role: '相关入口',
      confidence: 0.4,
      evidence: evidenceFor(entry, enriched)
    }],
    relatedTables: unique(entry.relatedTables || []),
    relatedConfigs: unique(entry.relatedConfigs || []),
    intentTags: enriched.semIntentTags,
    riskSignals: enriched.semRiskSignals,
    source: 'rule-fallback',
    reviewStatus: 'unreviewed'
  };
}

function parseJsonArray(text) {
  if (!text) return [];
  const start = text.indexOf('[');
  const end = text.lastIndexOf(']');
  if (start < 0 || end <= start) return [];
  try {
    return JSON.parse(text.substring(start, end + 1));
  } catch (e) {
    return [];
  }
}

function chunk(arr, size) {
  const result = [];
  for (let i = 0; i < arr.length; i += size) {
    result.push(arr.slice(i, i + size));
  }
  return result;
}

function sleep(ms) {
  return new Promise(resolve => setTimeout(resolve, ms));
}

function unique(values) {
  const seen = new Set();
  const result = [];
  for (const v of values || []) {
    const s = String(v).trim();
    if (s && !seen.has(s)) { seen.add(s); result.push(s); }
  }
  return result;
}

function uniqueEntryPoints(points) {
  const seen = new Set();
  const result = [];
  for (const p of points || []) {
    if (!p || !p.methodLabel) continue;
    const key = `${p.methodLabel}|${p.endpoint || ''}`;
    if (seen.has(key)) continue;
    seen.add(key);
    result.push({
      methodLabel: p.methodLabel,
      endpoint: p.endpoint || null,
      entryType: p.entryType || 'service',
      role: p.role || '相关入口',
      confidence: typeof p.confidence === 'number' ? p.confidence : 0.5,
      evidence: unique(p.evidence || [])
    });
  }
  return result;
}

function summarize(intents) {
  const byScope = {};
  const byType = {};
  const bySource = {};
  for (const i of intents) {
    byScope[i.scope] = (byScope[i.scope] || 0) + 1;
    byType[i.intentType] = (byType[i.intentType] || 0) + 1;
    bySource[i.source] = (bySource[i.source] || 0) + 1;
  }
  return { intents: intents.length, byScope, byType, bySource };
}

function readJson(file) {
  return JSON.parse(fs.readFileSync(file, 'utf8'));
}

function readJsonIfExists(file) {
  if (!fs.existsSync(file)) return null;
  return readJson(file);
}

function normalizeExternal(data) {
  if (!data) return [];
  if (Array.isArray(data)) return data;
  if (Array.isArray(data.intents)) return data.intents;
  return [];
}

if (require.main === module) {
  main().catch(e => {
    console.error('致命错误:', e.message);
    process.exit(1);
  });
}

module.exports = { main, enhanceBatch, clusterBusinessIntents, postEnhance };
