#!/usr/bin/env node

const fs = require('fs');
const path = require('path');
const { querySemanticDocuments } = require('./query-semantic-documents');
const { analyzeImpact } = require('./system-index-analyzer');

function buildRagContext(projectDir, query, options = {}) {
  const codeIndex = readJson(path.join(projectDir, 'code_index.json'));
  const systemIndex = readJson(path.join(projectDir, 'system_index.json'));
  const semanticHits = querySemanticDocuments(projectDir, query, { limit: options.limit || 10 });
  const analysisQueries = unique([
    query,
    ...semanticHits.hits.slice(0, 5).map(hit => queryFromHit(hit)).filter(Boolean)
  ]);
  const analyses = analysisQueries.map(item => ({
    query: item,
    impact: analyzeImpact(codeIndex, systemIndex, item)
  }));
  const merged = mergeAnalyses(analyses);
  return {
    schemaVersion: '0.1.0',
    generatedAt: new Date().toISOString(),
    projectName: systemIndex.projectName || codeIndex.projectName || path.basename(projectDir),
    query,
    inferredIntent: semanticHits.inferredIntent,
    semanticHits: semanticHits.hits,
    matchedNodes: semanticHits.hits.map(hit => ({
      nodeId: hit.nodeId,
      nodeType: hit.nodeType,
      docType: hit.docType,
      title: hit.title,
      score: hit.score,
      reasons: hit.reasons
    })),
    context: {
      entrypoints: merged.endpoints,
      classes: merged.classes,
      methods: merged.methods,
      configs: merged.configKeys,
      tables: merged.tables,
      dataResources: merged.dataResources,
      externalApis: merged.externalApis,
      methodFacts: merged.methodFacts,
      aopAdvices: merged.aopAdvices,
      dependencies: merged.dependencies,
      callChains: merged.callChains,
      unknowns: merged.unknowns
    }
  };
}

function mergeAnalyses(analyses) {
  const endpoints = uniqueBy(analyses.flatMap(a => a.impact.endpoints || []), endpoint => endpoint.id || `${endpoint.method} ${endpoint.path}`);
  const methods = uniqueBy(analyses.flatMap(a => a.impact.methods || []), 'id').slice(0, 160);
  const configKeys = uniqueBy(analyses.flatMap(a => a.impact.configKeys || []), item => `${item.key}:${item.file}:${item.value}`).slice(0, 120);
  const tables = uniqueBy(analyses.flatMap(a => a.impact.tables || []), 'name');
  const externalApis = uniqueBy(analyses.flatMap(a => a.impact.externalApis || []), item => item.id || item.target).slice(0, 120);
  const methodFacts = uniqueBy(analyses.flatMap(a => a.impact.methodFacts || []), item => item.id || `${item.ownerMethod}:${item.type}:${item.name}`).slice(0, 120);
  const aopAdvices = uniqueBy(analyses.flatMap(a => a.impact.aopAdvices || []), item => item.id || `${item.targetMethod}:${item.aspectClass}`);
  const dependencies = uniqueBy(analyses.flatMap(a => a.impact.dependencies || []), item => `${item.groupId}:${item.artifactId}`).slice(0, 80);
  const classMap = new Map();
  const dataResources = [];
  const callChains = [];
  const unknowns = [];

  for (const analysis of analyses) {
    const project = analysis.impact.hierarchy?.project;
    if (!project) continue;
    for (const klass of project.classes || []) {
      if (!classMap.has(klass.name)) {
        classMap.set(klass.name, {
          name: klass.name,
          file: klass.file,
          methods: [],
          configs: [],
          tables: [],
          dataResources: [],
          externalApis: [],
          unknowns: []
        });
      }
      const target = classMap.get(klass.name);
      target.methods.push(...(klass.methods || []).map(method => methodSummary(method)));
      target.configs.push(...(klass.configKeys || []));
      target.tables.push(...(klass.tables || []));
      target.dataResources.push(...(klass.dataResources || []));
      target.externalApis.push(...(klass.externalApis || []));
      target.unknowns.push(...(klass.unknowns || []));
    }
    for (const resource of project.dataResources || []) dataResources.push(resource);
    for (const item of project.unknowns || []) unknowns.push(item);
    for (const flow of project.interfaces || []) {
      callChains.push({
        entrypoint: `${flow.method || ''} ${flow.path || ''}`.trim(),
        handler: flow.handler,
        classes: (flow.classes || []).map(klass => ({
          name: klass.name,
          methods: (klass.methods || []).map(method => ({
            id: method.id,
            file: method.file,
            startLine: method.startLine,
            configs: (method.configKeys || []).map(config => config.key),
            tables: (method.tables || []).map(table => table.name),
            dataResources: method.dataResources || [],
            externalApis: (method.externalApis || []).map(api => api.target),
            downstream: method.downstream || [],
            valueRefs: method.valueRefs || [],
            unknowns: method.unknowns || []
          }))
        }))
      });
    }
  }

  const classes = [...classMap.values()].map(klass => ({
    ...klass,
    methods: uniqueBy(klass.methods, 'id').slice(0, 80),
    configs: uniqueBy(klass.configs, item => `${item.key}:${item.file}:${item.value}`).slice(0, 80),
    tables: uniqueBy(klass.tables, 'name'),
    dataResources: uniqueBy(klass.dataResources, item => `${item.type}:${item.name}:${item.value}:${item.ownerMethod || item.source || ''}`),
    externalApis: uniqueBy(klass.externalApis, item => item.id || item.target).slice(0, 60),
    unknowns: unique(klass.unknowns)
  })).sort((a, b) => b.methods.length - a.methods.length).slice(0, 80);

  return {
    endpoints,
    methods: methods.map(method => ({
      id: method.id,
      name: method.name,
      signature: method.signature,
      file: method.file,
      startLine: method.startLine,
      endLine: method.endLine,
      parameters: method.parameters || [],
      returnType: method.returnType,
      sourceSnippet: method.sourceSnippet
    })),
    classes,
    configKeys,
    tables,
    dataResources: uniqueBy(dataResources, item => `${item.type}:${item.name}:${item.value}:${item.ownerMethod || item.source || ''}`),
    externalApis,
    methodFacts,
    aopAdvices,
    dependencies,
    callChains: uniqueBy(callChains, item => `${item.entrypoint}:${item.handler}`).slice(0, 40),
    unknowns: unique(unknowns)
  };
}

function methodSummary(method) {
  return {
    id: method.id,
    name: method.name,
    file: method.file,
    startLine: method.startLine,
    endLine: method.endLine,
    configs: (method.configKeys || []).map(config => ({ key: config.key, value: config.value, file: config.file })),
    tables: (method.tables || []).map(table => ({ name: table.name, sources: table.sources })),
    dataResources: method.dataResources || [],
    externalApis: (method.externalApis || []).map(api => ({ target: api.target, source: api.source, file: api.file, line: api.line })),
    valueRefs: method.valueRefs || [],
    downstream: method.downstream || [],
    unknowns: method.unknowns || []
  };
}

function queryFromHit(hit) {
  if (hit.nodeType === 'Endpoint') {
    const match = String(hit.title || '').match(/[A-Z]+\s+(\S+)/);
    return match ? match[1] : hit.title;
  }
  if (hit.nodeType === 'ConfigKey' || hit.nodeType === 'Table') return hit.title;
  if (hit.nodeType === 'Method') return String(hit.title || '').replace(/^Method:/, '');
  return hit.title;
}

function saveRagContext(projectDir, context) {
  const dir = path.join(projectDir, '.ai-knowledge', 'rag_contexts');
  fs.mkdirSync(dir, { recursive: true });
  const file = path.join(dir, `${timestamp()}-${slug(context.query)}.json`);
  fs.writeFileSync(file, `${JSON.stringify(context, null, 2)}\n`);
  return file;
}

function timestamp() {
  return new Date().toISOString().replace(/[-:]/g, '').replace(/\..+$/, 'Z');
}

function slug(value) {
  return String(value || 'query')
    .replace(/[^\w\u4e00-\u9fa5]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 60) || 'query';
}

function readJson(file) {
  if (!fs.existsSync(file)) throw new Error(`Missing required file: ${file}`);
  return JSON.parse(fs.readFileSync(file, 'utf8'));
}

function uniqueBy(values, key) {
  const result = [];
  const seen = new Set();
  for (const value of values || []) {
    const id = typeof key === 'function' ? key(value) : value?.[key];
    if (!id || seen.has(id)) continue;
    seen.add(id);
    result.push(value);
  }
  return result;
}

function unique(values) {
  return [...new Set((values || []).filter(Boolean))];
}

if (require.main === module) {
  const projectDir = process.argv[2] ? path.resolve(process.argv[2]) : process.cwd();
  const query = process.argv.slice(3).join(' ');
  if (!query) {
    console.error('Usage: node tools/build-rag-context.js <projectDir> <query>');
    process.exit(1);
  }
  const context = buildRagContext(projectDir, query);
  const file = saveRagContext(projectDir, context);
  console.log(JSON.stringify({
    file,
    query,
    hits: context.semanticHits.length,
    entrypoints: context.context.entrypoints.length,
    classes: context.context.classes.length,
    methods: context.context.methods.length,
    configs: context.context.configs.length,
    tables: context.context.tables.length,
    externalApis: context.context.externalApis.length,
    methodFacts: context.context.methodFacts.length
  }, null, 2));
}

module.exports = { buildRagContext, saveRagContext };
