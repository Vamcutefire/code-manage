#!/usr/bin/env node

const fs = require('fs');
const path = require('path');
const { extractChineseTerms, extractDescriptionTerms } = require('./chinese-terms');

function main() {
  const projectDir = process.argv[2] ? path.resolve(process.argv[2]) : process.cwd();
  const knowledgeDir = path.join(projectDir, '.ai-knowledge');
  const codeIndex = readJson(path.join(projectDir, 'code_index.json'), true);
  const systemIndex = readJson(path.join(projectDir, 'system_index.json'), true);
  const graph = readJson(path.join(projectDir, 'knowledge_graph.json'), true);

  fs.mkdirSync(knowledgeDir, { recursive: true });
  fs.mkdirSync(path.join(knowledgeDir, 'requirement_cases'), { recursive: true });
  fs.mkdirSync(path.join(knowledgeDir, 'impact_reports'), { recursive: true });
  fs.mkdirSync(path.join(knowledgeDir, 'rag_contexts'), { recursive: true });

  writeJsonIfMissing(path.join(knowledgeDir, 'system_profile.json'), buildSystemProfile(projectDir, codeIndex, systemIndex, graph));
  // business_glossary 改为每次重新生成（从 code_index 自动扫描中文业务词）
  writeGlossary(path.join(knowledgeDir, 'business_glossary.json'), buildBusinessGlossary(codeIndex));
  writeJsonIfMissing(path.join(knowledgeDir, 'semantic_overrides.json'), { schemaVersion: '0.1.0', overrides: [] });
  writeJsonIfMissing(path.join(knowledgeDir, 'human_corrections.json'), { schemaVersion: '0.1.0', corrections: [] });
  writeJsonIfMissing(path.join(knowledgeDir, 'recall_eval_queries.json'), buildRecallEvalQueries(systemIndex));

  const created = fs.readdirSync(knowledgeDir).sort();
  console.log(JSON.stringify({
    projectDir,
    knowledgeDir,
    files: created,
    directories: ['requirement_cases', 'impact_reports', 'rag_contexts']
  }, null, 2));
}

function buildSystemProfile(projectDir, codeIndex, systemIndex, graph) {
  const source = systemIndex.source || {};
  return {
    schemaVersion: '0.1.0',
    systemId: systemIndex.projectName || codeIndex.projectName || graph.projectName || path.basename(projectDir),
    systemName: systemIndex.projectName || codeIndex.projectName || graph.projectName || path.basename(projectDir),
    domains: [],
    repoPath: projectDir,
    owners: [],
    source: {
      projectVersion: source.projectVersion || null,
      gitBranch: source.gitBranch || null,
      gitCommit: source.gitCommit || null,
      gitShortCommit: source.gitShortCommit || null,
      gitDirty: Boolean(source.gitDirty),
      generatedAt: graph.meta?.generatedAt || null
    },
    indexFiles: {
      codeIndex: 'code_index.json',
      systemIndex: 'system_index.json',
      knowledgeGraph: 'knowledge_graph.json'
    },
    indexSummary: {
      files: countFiles(codeIndex),
      endpoints: systemIndex.summary?.endpoints ?? count(systemIndex.endpoints),
      externalApis: systemIndex.summary?.externalApis ?? count(systemIndex.externalApis),
      configKeys: systemIndex.summary?.configKeys ?? count(systemIndex.configKeys),
      tables: systemIndex.summary?.tables ?? count(systemIndex.tables),
      dependencies: systemIndex.summary?.dependencies ?? count(systemIndex.dependencies),
      graphNodes: graph.summary?.nodes ?? count(graph.nodes),
      graphEdges: graph.summary?.edges ?? count(graph.edges)
    }
  };
}

/**
 * 从 code_index 自动扫描中文业务词，生成 business_glossary。
 * 不包含任何硬编码业务词，完全从 javadoc 和注解 description 中提取。
 */
function buildBusinessGlossary(codeIndex) {
  const termMap = new Map();  // term → { meaning, aliases, evidence, count }

  for (const file of codeIndex.files || []) {
    for (const klass of file.classes || []) {
      for (const method of klass.methods || []) {
        const methodId = method.id || `${klass.qualifiedName || klass.name}#${method.name}`;
        // 来源 1：javadoc 中文短语
        const javadocTerms = extractChineseTerms(method.javadoc);
        // 来源 2：注解 description 等字符串属性中的中文
        const descTerms = extractDescriptionTerms(method.sourceSnippet);

        for (const term of [...javadocTerms, ...descTerms]) {
          if (!termMap.has(term)) {
            termMap.set(term, { term, meaning: term, aliases: [], evidence: [], count: 0 });
          }
          const entry = termMap.get(term);
          entry.count++;
          if (entry.evidence.length < 5) {
            entry.evidence.push(methodId);
          }
        }
      }
    }
  }

  const terms = Array.from(termMap.values())
    .filter(t => t.count >= 1)
    .map(t => ({
      term: t.term,
      meaning: t.meaning,
      aliases: t.aliases,
      evidence: t.evidence,
      confidence: Math.min(0.8, 0.4 + t.count * 0.05),
      source: 'auto-extracted',
      status: 'needs-review'
    }))
    .sort((a, b) => b.count - a.count);

  return { schemaVersion: '0.1.0', terms };
}

function buildRecallEvalQueries(systemIndex) {
  const queries = [];
  const realTime = (systemIndex.endpoints || []).find(endpoint => String(endpoint.path || '').includes('/query/realTime'));
  if (realTime) {
    queries.push({
      query: `${realTime.path} 响应时长太长`,
      expectedNodes: [`endpoint:${realTime.method || ''} ${realTime.path}`],
      intent: 'performance-analysis',
      notes: '初始化示例，可根据实际召回结果调整 expectedNodes'
    });
  }
  queries.push({
    query: 'saveLogs 是哪里调用的',
    expectedNodes: [],
    intent: 'trace-callers',
    notes: '初始化示例，后续人工补充精确 expectedNodes'
  });
  queries.push({
    query: 'av.avh.disabled 影响什么',
    expectedNodes: ['config:av.avh.disabled'],
    intent: 'config-impact',
    notes: '初始化示例'
  });
  queries.push({
    query: 'real_av_request_record 谁写入',
    expectedNodes: ['table:real_av_request_record'],
    intent: 'data-lineage',
    notes: '初始化示例'
  });
  return { schemaVersion: '0.1.0', queries };
}

function addTerm(terms, term, meaning, aliases, evidence, confidence) {
  terms.push({
    term,
    meaning,
    aliases,
    evidence: [...new Set(evidence)].slice(0, 10),
    confidence,
    source: 'init-ai-knowledge',
    status: 'needs-review'
  });
}

function evidenceFromEndpoints(systemIndex, needle) {
  const lowerNeedle = String(needle || '').toLowerCase();
  return (systemIndex.endpoints || [])
    .filter(endpoint => JSON.stringify(endpoint).toLowerCase().includes(lowerNeedle))
    .map(endpoint => `${endpoint.method || ''} ${endpoint.path || ''}`.trim());
}

function evidenceFromExternalApis(systemIndex, needle) {
  const lowerNeedle = String(needle || '').toLowerCase();
  return (systemIndex.externalApis || [])
    .filter(api => JSON.stringify(api).toLowerCase().includes(lowerNeedle))
    .map(api => api.target || api.id || api.name)
    .filter(Boolean);
}

function writeJsonIfMissing(file, value) {
  if (fs.existsSync(file)) {
    console.log(`skip existing ${file}`);
    return;
  }
  fs.writeFileSync(file, `${JSON.stringify(value, null, 2)}\n`);
}

/** 覆盖写入 glossary（每次重新生成） */
function writeGlossary(file, value) {
  fs.writeFileSync(file, `${JSON.stringify(value, null, 2)}\n`);
  console.log(`regenerated ${file} (${value.terms?.length || 0} terms)`);
}

function readJson(file, required) {
  if (!fs.existsSync(file)) {
    if (required) throw new Error(`Missing required file: ${file}`);
    return null;
  }
  return JSON.parse(fs.readFileSync(file, 'utf8'));
}

function count(value) {
  return Array.isArray(value) ? value.length : 0;
}

function countFiles(codeIndex) {
  return Array.isArray(codeIndex.files) ? codeIndex.files.length : 0;
}

main();
