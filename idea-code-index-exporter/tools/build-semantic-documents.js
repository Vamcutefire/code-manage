#!/usr/bin/env node

const fs = require('fs');
const path = require('path');
const { analyzeImpact } = require('./system-index-analyzer');
const { extractChineseTerms } = require('./chinese-terms');

function main() {
  const projectDir = process.argv[2] ? path.resolve(process.argv[2]) : process.cwd();
  const knowledgeDir = path.join(projectDir, '.ai-knowledge');
  const codeIndex = readJson(path.join(projectDir, 'code_index.json'));
  const systemIndex = readJson(path.join(projectDir, 'system_index.json'));
  const graph = readJson(path.join(projectDir, 'knowledge_graph.json'));
  const glossary = readJsonIfExists(path.join(knowledgeDir, 'business_glossary.json')) || { terms: [] };
  const overrides = readJsonIfExists(path.join(knowledgeDir, 'semantic_overrides.json')) || { overrides: [] };
  const intentDict = readJsonIfExists(path.join(projectDir, 'intent_dict.json'))
    || readJsonIfExists(path.join(knowledgeDir, 'intent_dict.generated.json'))
    || { intents: [] };

  fs.mkdirSync(knowledgeDir, { recursive: true });

  const context = buildContext(codeIndex, systemIndex, graph, glossary, overrides, intentDict);
  const documents = [
    ...buildEndpointDocs(context),
    ...buildMethodDocs(context),
    ...buildConfigDocs(context),
    ...buildTableDocs(context),
    ...buildExternalApiDocs(context),
    ...buildMethodFactDocs(context),
    ...buildDependencyDocs(context)
  ];

  const output = {
    schemaVersion: '1.0',
    generatedAt: new Date().toISOString(),
    projectName: systemIndex.projectName || codeIndex.projectName || graph.projectName || path.basename(projectDir),
    source: {
      codeIndex: 'code_index.json',
      systemIndex: 'system_index.json',
      knowledgeGraph: 'knowledge_graph.json',
      businessGlossary: '.ai-knowledge/business_glossary.json',
      semanticOverrides: '.ai-knowledge/semantic_overrides.json',
      intentDict: fs.existsSync(path.join(projectDir, 'intent_dict.json'))
        ? 'intent_dict.json'
        : '.ai-knowledge/intent_dict.generated.json'
    },
    summary: summarize(documents),
    documents
  };

  const target = path.join(knowledgeDir, 'semantic_documents.json');
  fs.writeFileSync(target, `${JSON.stringify(output, null, 2)}\n`);
  console.log(JSON.stringify({ target, summary: output.summary }, null, 2));
}

function buildContext(codeIndex, systemIndex, graph, glossary, overrides, intentDict = { intents: [] }) {
  const methods = flattenMethods(codeIndex);
  const methodById = new Map(methods.map(method => [method.id, method]));
  const endpointByHandler = groupBy(systemIndex.endpoints || [], endpoint => endpoint.handler);
  const externalByCaller = groupBy(systemIndex.externalApis || [], api => api.caller);
  const factsByMethod = groupBy(systemIndex.methodFacts || [], fact => fact.ownerMethod);
  const mapperByMethod = buildMapperByMethod(systemIndex);
  const tableByName = new Map((systemIndex.tables || []).map(table => [table.name, table]));
  const configByMethod = buildConfigByMethod(systemIndex);
  const graphWindow = buildGraphWindow(graph);
  const glossaryTerms = normalizeGlossary(glossary);
  const intentIndex = buildIntentIndex(intentDict);
  const endpointImpactById = new Map();
  return {
    codeIndex,
    systemIndex,
    graph,
    methods,
    methodById,
    endpointByHandler,
    externalByCaller,
    factsByMethod,
    mapperByMethod,
    tableByName,
    configByMethod,
    graphWindow,
    glossaryTerms,
    intentIndex,
    endpointImpactById,
    overrides: overrides.overrides || []
  };
}

function buildEndpointDocs(ctx) {
  return (ctx.systemIndex.endpoints || []).flatMap(endpoint => {
    const handler = ctx.methodById.get(endpoint.handler);
    const related = endpointRelations(endpoint, ctx);
    const intents = intentsForEndpoint(endpoint, ctx);
    const primaryIntent = intents[0];
    const title = primaryIntent ? endpointTitle(primaryIntent.intent) : `${endpoint.method} ${endpoint.path}`;
    const handlerCalls = (handler?.calls || []).map(call => call.targetMethod).filter(Boolean);
    const relatedMethods = unique(compact([
      endpoint.handler,
      ...handlerCalls,
      ...related.downstreamLabels
    ])).slice(0, 40);
    const relatedEndpoints = unique(compact([`${endpoint.method} ${endpoint.path}`]));
    const relatedConfigs = unique((related.configKeys || []).map(item => item.key).filter(Boolean));
    const intentTerms = intentBusinessTerms(intents);
    const base = [
      endpoint.method,
      endpoint.path,
      endpoint.handler,
      endpoint.className,
      endpoint.file,
      handler?.sourceSnippet,
      ...related.downstreamLabels,
      ...related.configKeys.map(item => item.key),
      ...related.tables.map(item => item.name),
      ...related.externalApis.map(item => item.target),
      ...related.facts.map(item => `${item.type} ${item.subtype} ${item.name}`)
    ];
    return [
      createDoc({
        docId: `endpoint:${endpoint.id}:identity`,
        nodeId: `Endpoint:${endpoint.id}`,
        nodeType: 'Endpoint',
        docType: 'identity-doc',
        title,
        summary: endpointSummary(endpoint, relatedMethods, relatedConfigs),
        exactTerms: compact([endpoint.path, endpoint.handler, endpoint.className, methodName(endpoint.handler)]),
        technicalTerms: compact(['http', endpoint.method, 'controller', 'endpoint']),
        relationTerms: ['入口', '接口', 'handler', '调用链'],
        businessTerms: intentTerms,
        intentTags: ['trace-call-chain', 'impact-analysis', 'bug-analysis'],
        riskSignals: riskSignalsFor(related),
        questionExamples: [
          ...(primaryIntent ? [
            `${primaryIntent.intent}在哪里`,
            `${primaryIntent.intent}没有数据可能是什么原因`
          ] : []),
          `${endpoint.path} 在哪里`,
          `${endpoint.path} 调用了哪些方法`,
          `${endpoint.path} 涉及哪些配置和库表`
        ],
        relatedEndpoints,
        relatedMethods,
        relatedConfigs,
        evidenceRefs: compact([`system_index:endpoint:${endpoint.id}`, endpoint.file && `${endpoint.file}:${endpoint.line || ''}`]),
        baseText: base,
        ctx
      }),
      createDoc({
        docId: `endpoint:${endpoint.id}:risk`,
        nodeId: `Endpoint:${endpoint.id}`,
        nodeType: 'Endpoint',
        docType: 'risk-doc',
        title: `${title}风险分析`,
        summary: endpointSummary(endpoint, relatedMethods, relatedConfigs),
        exactTerms: compact([endpoint.path, endpoint.handler]),
        technicalTerms: compact(['performance', 'latency', 'timeout', 'slow', 'database', 'redis', 'mq', 'external-api']),
        relationTerms: ['响应时长', '接口慢', '超时', '性能', '外部接口', '数据库', '缓存', '异步'],
        businessTerms: intentTerms,
        intentTags: ['performance-analysis', 'external-dependency-analysis', 'data-lineage', 'config-impact'],
        riskSignals: riskSignalsFor(related),
        questionExamples: [
          ...(primaryIntent ? [
            `${primaryIntent.intent}为什么慢`,
            `${primaryIntent.intent}返回空`
          ] : []),
          `${endpoint.path} 响应时长太长`,
          `${endpoint.path} 为什么慢`,
          `${endpoint.path} 是否调用外部接口`,
          `${endpoint.path} 是否涉及 Redis 或数据库`
        ],
        relatedEndpoints,
        relatedMethods,
        relatedConfigs,
        evidenceRefs: compact([`system_index:endpoint:${endpoint.id}`, `method:${endpoint.handler}`]),
        baseText: base,
        ctx
      })
    ];
  });
}

function buildMethodDocs(ctx) {
  return ctx.methods.map(method => {
    const related = methodRelations(method.id, ctx);
    const params = (method.parameters || []).map(param => `${param.type || ''} ${param.name || ''}`.trim());
    return createDoc({
      docId: `method:${method.id}:flow`,
      nodeId: `Method:${method.id}`,
      nodeType: 'Method',
      docType: 'flow-doc',
      title: method.id,
      exactTerms: compact([method.id, method.name, method.signature, method.className, method.file, ...params]),
      technicalTerms: compact([
        ...annotationTerms(method.annotations),
        ...callTerms(method.calls),
        method.returnType,
        'method',
        'class'
      ]),
      relationTerms: compact([
        '方法',
        '调用',
        related.upstreamLabels.length ? '上游调用' : null,
        related.downstreamLabels.length ? '下游调用' : null,
        related.tables.length ? '数据库 表 SQL Mapper' : null,
        related.configKeys.length ? '配置 开关' : null,
        related.externalApis.length ? '外部接口 RPC HTTP IDL' : null,
        related.facts.length ? '异步 Redis MQ AOP 事务' : null
      ]),
      intentTags: intentTagsForMethod(method, related),
      riskSignals: riskSignalsFor(related),
      questionExamples: [
        `${method.name} 是哪里调用的`,
        `${method.name} 影响哪些接口`,
        `${method.name} 涉及哪些配置和库表`,
        `修改 ${method.name} 有什么影响`
      ],
      evidenceRefs: compact([`code_index:method:${method.id}`, method.file && `${method.file}:${method.startLine || ''}`]),
      baseText: [
        method.id,
        method.name,
        method.signature,
        method.className,
        method.file,
        method.sourceSnippet,
        ...params,
        ...related.endpoints.map(endpoint => `${endpoint.method} ${endpoint.path}`),
        ...related.upstreamLabels,
        ...related.downstreamLabels,
        ...related.configKeys.map(item => `${item.key} ${item.value || ''}`),
        ...related.tables.map(item => item.name),
        ...related.externalApis.map(item => `${item.target} ${item.source || ''}`),
        ...related.facts.map(item => `${item.type} ${item.subtype} ${item.name} ${item.evidence || ''}`)
      ],
      ctx
    });
  });
}

function buildConfigDocs(ctx) {
  return (ctx.systemIndex.configKeys || []).map((config, index) => {
    const relatedMethods = methodsUsingConfig(config, ctx);
    return createDoc({
      docId: `config:${config.key}:${index}`,
      nodeId: `ConfigKey:${config.key}`,
      nodeType: 'ConfigKey',
      docType: 'config-doc',
      title: config.key,
      exactTerms: compact([config.key, config.value, config.ownerClass, config.ownerField, config.file]),
      technicalTerms: ['config', 'configuration', 'properties', '开关', '配置'],
      relationTerms: ['读取配置', '配置影响', '配置值', '环境覆盖'],
      intentTags: ['config-impact', 'impact-analysis', 'bug-analysis'],
      riskSignals: ['reads-config', config.value == null ? 'unknown-config-value' : 'known-config-value'],
      questionExamples: [
        `${config.key} 影响什么`,
        `${config.key} 在哪里使用`,
        `修改配置 ${config.key} 会影响哪些接口`
      ],
      evidenceRefs: compact([`system_index:config:${config.key}`, config.file]),
      baseText: [
        config.key,
        config.value,
        config.file,
        config.source,
        config.ownerClass,
        config.ownerField,
        ...(config.accessorMethods || []),
        ...relatedMethods.map(method => method.id)
      ],
      ctx
    });
  });
}

function buildTableDocs(ctx) {
  return (ctx.systemIndex.tables || []).map(table => {
    const mappers = (ctx.systemIndex.mapperStatements || []).filter(mapper => (mapper.tables || []).includes(table.name));
    return createDoc({
      docId: `table:${table.name}`,
      nodeId: `Table:${table.name}`,
      nodeType: 'Table',
      docType: 'data-doc',
      title: table.name,
      exactTerms: compact([table.name, ...mappers.map(mapper => mapper.namespace), ...mappers.map(mapper => mapper.statementId)]),
      technicalTerms: compact(['mysql', 'database', 'table', 'sql', 'mybatis', 'mapper', ...mappers.map(mapper => mapper.operation)]),
      relationTerms: ['数据库', '库表', '写入', '读取', '删除', '更新', '数据血缘'],
      intentTags: ['data-lineage', 'impact-analysis', 'bug-analysis'],
      riskSignals: ['uses-database'],
      questionExamples: [
        `${table.name} 谁写入`,
        `${table.name} 被哪些接口使用`,
        `修改表 ${table.name} 影响哪些代码`
      ],
      evidenceRefs: compact([`system_index:table:${table.name}`, ...(table.sources || [])]),
      baseText: [
        table.name,
        ...(table.sources || []),
        ...mappers.map(mapper => `${mapper.operation} ${mapper.namespace} ${mapper.statementId} ${mapper.sql || ''}`)
      ],
      ctx
    });
  });
}

function buildExternalApiDocs(ctx) {
  return (ctx.systemIndex.externalApis || []).map(api => createDoc({
    docId: `external:${api.id}`,
    nodeId: `ExternalApi:${api.target || api.id}`,
    nodeType: 'ExternalApi',
    docType: 'external-doc',
    title: api.target || api.id,
    exactTerms: compact([api.target, api.callMethod, api.caller, api.file]),
    technicalTerms: compact(['external-api', 'http', 'rpc', 'idl', 'client', api.source, api.fallbackReason]),
    relationTerms: ['外部接口', '外部调用', '下游系统', '超时', '降级', '依赖'],
    intentTags: ['external-dependency-analysis', 'performance-analysis', 'impact-analysis', 'bug-analysis'],
    riskSignals: compact(['calls-external-api', api.fallbackReason ? 'external-target-unresolved' : null]),
    questionExamples: [
      `${api.target || api.callMethod} 谁调用`,
      `哪些代码调用外部接口 ${api.target || api.callMethod}`,
      `接口慢是否和 ${api.target || api.callMethod} 有关`
    ],
    evidenceRefs: compact([`system_index:external:${api.id}`, api.file && `${api.file}:${api.line || ''}`]),
    baseText: [api.id, api.target, api.source, api.caller, api.file, api.callMethod, api.fallbackReason],
    ctx
  }));
}

function buildMethodFactDocs(ctx) {
  return (ctx.systemIndex.methodFacts || [])
    .filter(fact => ['cache', 'mq', 'async', 'transaction', 'scheduled', 'listener', 'fallback'].includes(fact.type))
    .map(fact => createDoc({
      docId: `fact:${fact.id}`,
      nodeId: `${fact.type}:${fact.id}`,
      nodeType: fact.type === 'cache' ? 'RedisOperation' : fact.type === 'mq' ? 'MQTopic' : 'MethodFact',
      docType: `${fact.type}-doc`,
      title: fact.name || fact.id,
      exactTerms: compact([fact.name, fact.value, fact.ownerMethod, fact.evidence, fact.file]),
      technicalTerms: compact([fact.type, fact.subtype, fact.source]),
      relationTerms: relationTermsForFact(fact),
      intentTags: intentTagsForFact(fact),
      riskSignals: riskSignalsForFact(fact),
      questionExamples: [
        `${fact.name || fact.type} 在哪里使用`,
        `${fact.ownerMethod || ''} 是否涉及 ${fact.type}`,
        `接口是否受 ${fact.type} 影响`
      ],
      evidenceRefs: compact([`system_index:methodFact:${fact.id}`, fact.file && `${fact.file}:${fact.line || ''}`]),
      baseText: [fact.id, fact.type, fact.subtype, fact.name, fact.value, fact.ownerMethod, fact.evidence, fact.reason],
      ctx
    }));
}

function buildDependencyDocs(ctx) {
  return (ctx.systemIndex.dependencies || []).map(dep => createDoc({
    docId: `dependency:${dep.groupId}:${dep.artifactId}`,
    nodeId: `Dependency:${dep.groupId}:${dep.artifactId}`,
    nodeType: 'Dependency',
    docType: 'dependency-doc',
    title: `${dep.groupId}:${dep.artifactId}`,
    exactTerms: compact([dep.groupId, dep.artifactId, dep.version]),
    technicalTerms: ['dependency', 'maven', 'jar', 'pom'],
    relationTerms: ['依赖', 'jar 包', '第三方库'],
    intentTags: ['dependency-analysis', 'impact-analysis'],
    riskSignals: ['uses-dependency'],
    questionExamples: [
      `${dep.artifactId} 在哪里使用`,
      `项目依赖 ${dep.artifactId} 有什么影响`
    ],
    evidenceRefs: compact([dep.file || 'pom.xml']),
    baseText: [dep.groupId, dep.artifactId, dep.version, dep.file],
    ctx
  }));
}

function createDoc(input) {
  const businessTerms = unique(compact([
    ...(input.businessTerms || []),
    ...inferBusinessTerms([
    ...input.exactTerms,
    ...input.technicalTerms,
    ...input.relationTerms,
    ...(input.baseText || [])
    ], input.ctx.glossaryTerms)
  ]));
  const exactTerms = unique(compact(flatMap(input.exactTerms, splitTerms)));
  const technicalTerms = unique(compact(flatMap(input.technicalTerms, splitTerms)));
  const relationTerms = unique(compact(flatMap(input.relationTerms, splitTerms)));
  const questionExamples = unique(compact(input.questionExamples));
  const relatedEndpoints = unique(compact(input.relatedEndpoints));
  const relatedMethods = unique(compact(input.relatedMethods));
  const relatedConfigs = unique(compact(input.relatedConfigs));
  const relatedTables = unique(compact(input.relatedTables));
  const summary = input.summary || defaultSummary(input, relatedEndpoints, relatedMethods, relatedConfigs, relatedTables);
  const searchText = unique(compact([
    input.title,
    summary,
    ...exactTerms,
    ...businessTerms,
    ...technicalTerms,
    ...relationTerms,
    ...(input.intentTags || []),
    ...(input.riskSignals || []),
    ...questionExamples,
    ...compact(input.baseText).map(shorten)
  ])).join(' ');
  return {
    schemaVersion: '1.0',
    docId: input.docId,
    nodeId: input.nodeId,
    nodeType: input.nodeType,
    docType: input.docType,
    title: input.title,
    summary,
    businessTerms,
    questionExamples,
    relatedEndpoints,
    relatedMethods,
    relatedConfigs,
    relatedTables,
    riskSignals: unique(compact(input.riskSignals)),
    exactTerms,
    technicalTerms,
    relationTerms,
    intentTags: unique(compact(input.intentTags)),
    searchText,
    evidenceRefs: unique(compact(input.evidenceRefs)),
    confidence: confidenceFor(input, businessTerms)
  };
}

function buildIntentIndex(intentDict) {
  const byMethod = new Map();
  const byEndpoint = new Map();
  for (const intent of intentDict.intents || []) {
    for (const entryPoint of intent.entryPoints || []) {
      if (entryPoint.methodLabel) {
        addToMapList(byMethod, entryPoint.methodLabel, intent);
      }
      if (entryPoint.endpoint) {
        addToMapList(byEndpoint, entryPoint.endpoint, intent);
      }
    }
  }
  return { byMethod, byEndpoint };
}

function intentsForEndpoint(endpoint, ctx) {
  const endpointKey = `${endpoint.method} ${endpoint.path}`;
  return uniqueBy([
    ...(ctx.intentIndex.byMethod.get(endpoint.handler) || []),
    ...(ctx.intentIndex.byEndpoint.get(endpointKey) || [])
  ], intent => `${intent.scope || ''}:${intent.intent || ''}`);
}

function intentBusinessTerms(intents) {
  return unique(compact(intents.flatMap(intent => [
    intent.intent,
    ...(intent.synonyms || []),
    ...(intent.keywords || [])
  ])));
}

function endpointTitle(intent) {
  const value = String(intent || '').trim();
  if (!value) return value;
  return value.includes('接口') ? value : `${value}接口`;
}

function endpointSummary(endpoint, relatedMethods, relatedConfigs) {
  const parts = [
    `接口 ${endpoint.method} ${endpoint.path} 由 ${endpoint.handler} 处理。`
  ];
  if (relatedMethods.length > 1) {
    parts.push(`可追踪相关方法 ${relatedMethods.slice(0, 5).join('、')}。`);
  }
  if (relatedConfigs.length) {
    parts.push(`涉及配置 ${relatedConfigs.slice(0, 5).join('、')}。`);
  }
  return parts.join('');
}

function defaultSummary(input, relatedEndpoints, relatedMethods, relatedConfigs, relatedTables) {
  const parts = [`${input.title} 对应 ${input.nodeType} 节点 ${input.nodeId}。`];
  if (relatedEndpoints.length) parts.push(`相关接口 ${relatedEndpoints.slice(0, 5).join('、')}。`);
  if (relatedMethods.length) parts.push(`相关方法 ${relatedMethods.slice(0, 5).join('、')}。`);
  if (relatedConfigs.length) parts.push(`相关配置 ${relatedConfigs.slice(0, 5).join('、')}。`);
  if (relatedTables.length) parts.push(`相关表 ${relatedTables.slice(0, 5).join('、')}。`);
  return parts.join('');
}

function methodRelations(methodId, ctx) {
  const endpoints = ctx.endpointByHandler.get(methodId) || [];
  const externalApis = ctx.externalByCaller.get(methodId) || [];
  const facts = ctx.factsByMethod.get(methodId) || [];
  const mappers = ctx.mapperByMethod.get(methodId) || [];
  const tables = uniqueBy(mappers.flatMap(mapper => mapper.tables || []).map(name => ctx.tableByName.get(name) || { name }), 'name');
  const configKeys = ctx.configByMethod.get(methodId) || [];
  const graph = ctx.graphWindow.get(`Method:${methodId}`) || { out: [], in: [] };
  const downstreamLabels = graph.out.slice(0, 20).map(edge => edge.toLabel || edge.to);
  const upstreamLabels = graph.in.slice(0, 20).map(edge => edge.fromLabel || edge.from);
  return { endpoints, externalApis, facts, mappers, tables, configKeys, downstreamLabels, upstreamLabels };
}

function endpointRelations(endpoint, ctx) {
  if (!ctx.endpointImpactById.has(endpoint.id)) {
    ctx.endpointImpactById.set(endpoint.id, analyzeImpact(ctx.codeIndex, ctx.systemIndex, endpoint.path));
  }
  const impact = ctx.endpointImpactById.get(endpoint.id);
  const direct = methodRelations(endpoint.handler, ctx);
  return {
    endpoints: impact.endpoints || direct.endpoints,
    externalApis: uniqueBy([...(impact.externalApis || []), ...direct.externalApis], item => item.id || item.target),
    facts: uniqueBy([...(impact.methodFacts || []), ...direct.facts], item => item.id || `${item.ownerMethod}:${item.type}:${item.name}`),
    mappers: uniqueBy([...(impact.mapperStatements || []), ...direct.mappers], item => item.id || `${item.namespace}:${item.statementId}`),
    tables: uniqueBy([...(impact.tables || []), ...direct.tables], 'name'),
    configKeys: uniqueBy([...(impact.configKeys || []), ...direct.configKeys], item => `${item.key}:${item.file}:${item.value}`),
    downstreamLabels: unique([...(impact.methods || []).map(method => method.id), ...direct.downstreamLabels]).slice(0, 80),
    upstreamLabels: direct.upstreamLabels
  };
}

function buildMapperByMethod(systemIndex) {
  const result = new Map();
  for (const mapper of systemIndex.mapperStatements || []) {
    const idPrefix = `${mapper.namespace}#${mapper.statementId}`;
    for (const methodId of [idPrefix, `${idPrefix}()`]) {
      if (!result.has(methodId)) result.set(methodId, []);
      result.get(methodId).push(mapper);
    }
  }
  return result;
}

function buildConfigByMethod(systemIndex) {
  const result = new Map();
  for (const config of systemIndex.configKeys || []) {
    for (const method of config.accessorMethods || []) {
      const methodId = method.replace('(*)', '');
      if (!result.has(methodId)) result.set(methodId, []);
      result.get(methodId).push(config);
    }
  }
  return result;
}

function buildGraphWindow(graph) {
  const nodes = new Map((graph.nodes || []).map(node => [node.id, node]));
  const result = new Map();
  for (const edge of graph.edges || []) {
    if (!result.has(edge.from)) result.set(edge.from, { out: [], in: [] });
    if (!result.has(edge.to)) result.set(edge.to, { out: [], in: [] });
    result.get(edge.from).out.push({ ...edge, toLabel: nodes.get(edge.to)?.label });
    result.get(edge.to).in.push({ ...edge, fromLabel: nodes.get(edge.from)?.label });
  }
  return result;
}

function flattenMethods(codeIndex) {
  const result = [];
  for (const file of codeIndex.files || []) {
    for (const klass of file.classes || []) walkClass(klass, file, result);
  }
  return result;
}

function walkClass(klass, file, result) {
  for (const method of klass.methods || []) {
    result.push({
      ...method,
      classId: klass.id,
      className: klass.qualifiedName || klass.id || klass.name,
      file: method.file || file.path,
      imports: file.imports || []
    });
  }
  for (const inner of klass.innerClasses || []) walkClass(inner, file, result);
}

function methodsUsingConfig(config, ctx) {
  const ids = new Set(config.accessorMethods || []);
  return ctx.methods.filter(method => ids.has(method.id) || String(method.sourceSnippet || '').includes(config.key));
}

function riskSignalsFor(related) {
  return unique(compact([
    related.externalApis?.length ? 'calls-external-api' : null,
    related.tables?.length ? 'uses-database' : null,
    related.configKeys?.length ? 'reads-config' : null,
    related.facts?.some(fact => fact.type === 'cache') ? 'uses-redis' : null,
    related.facts?.some(fact => fact.type === 'mq') ? 'uses-mq' : null,
    related.facts?.some(fact => fact.type === 'async') ? 'has-async' : null,
    related.facts?.some(fact => fact.type === 'transaction') ? 'has-transaction' : null,
    related.facts?.some(fact => fact.type === 'fallback') ? 'has-fallback' : null
  ]));
}

function riskSignalsForFact(fact) {
  const map = {
    cache: ['uses-redis', 'runtime-key-dependent'],
    mq: ['uses-mq', 'async-message'],
    async: ['has-async', 'thread-pool-target-may-be-runtime'],
    transaction: ['has-transaction'],
    scheduled: ['scheduled-entry'],
    listener: ['listener-entry'],
    fallback: ['has-fallback', 'external-call-risk']
  };
  return map[fact.type] || [fact.type];
}

function intentTagsForFact(fact) {
  const map = {
    cache: ['data-lineage', 'performance-analysis'],
    mq: ['data-lineage', 'impact-analysis'],
    async: ['trace-call-chain', 'performance-analysis'],
    transaction: ['impact-analysis', 'bug-analysis'],
    scheduled: ['trace-call-chain', 'impact-analysis'],
    listener: ['trace-call-chain', 'impact-analysis'],
    fallback: ['performance-analysis', 'bug-analysis']
  };
  return map[fact.type] || ['impact-analysis'];
}

function relationTermsForFact(fact) {
  const map = {
    cache: ['Redis', '缓存', 'key', '数据源'],
    mq: ['MQ', '消息', 'topic', '发布', '消费'],
    async: ['异步', '线程池', 'submit', 'execute'],
    transaction: ['事务', '数据库一致性'],
    scheduled: ['定时任务', '调度'],
    listener: ['监听器', '消费入口'],
    fallback: ['降级', '重试', '超时']
  };
  return map[fact.type] || [fact.type];
}

function intentTagsForMethod(method, related) {
  return unique(compact([
    'trace-call-chain',
    'impact-analysis',
    related.tables.length ? 'data-lineage' : null,
    related.configKeys.length ? 'config-impact' : null,
    related.externalApis.length ? 'external-dependency-analysis' : null,
    riskSignalsFor(related).some(item => ['calls-external-api', 'uses-database', 'uses-redis', 'has-async'].includes(item)) ? 'performance-analysis' : null,
    method.name && /save|insert|update|delete|query|get|find|select/i.test(method.name) ? 'bug-analysis' : null
  ]));
}

function inferBusinessTerms(values, glossaryTerms) {
  const rawText = compact(values).join(' ');
  const result = [];

  // 来源 1：glossary 匹配（glossary 已改为从 code_index 自动扫描）
  for (const item of glossaryTerms) {
    if (rawText.toLowerCase().includes(item.term.toLowerCase())) {
      result.push(item.meaning, item.term, ...(item.aliases || []));
    }
  }

  // 来源 2：直接从原始文本提取中文短语（不经过任何映射表）
  result.push(...extractChineseTerms(rawText));

  return unique(compact(result));
}

function normalizeGlossary(glossary) {
  return (glossary.terms || []).map(term => ({
    term: term.term || '',
    meaning: term.meaning || '',
    aliases: term.aliases || []
  })).filter(term => term.term);
}

function splitTerms(value) {
  const text = String(value || '');
  return unique(compact([
    text,
    ...text.split(/[\s,;:()#<>.[\]{}"'`/\\|-]+/),
    ...text.replace(/([a-z0-9])([A-Z])/g, '$1 $2').split(/\s+/),
    ...text.split('_')
  ])).filter(term => term.length > 1 || /[\u4e00-\u9fa5]/.test(term));
}

function annotationTerms(annotations) {
  return (annotations || []).map(annotation => String(annotation).replace(/^.*\./, ''));
}

function callTerms(calls) {
  return (calls || []).flatMap(call => [call.methodName, call.targetMethod]);
}

function methodName(methodId) {
  const match = String(methodId || '').match(/#([^#(]+)/);
  return match ? match[1] : null;
}

function confidenceFor(input, businessTerms) {
  let confidence = 0.55;
  if ((input.evidenceRefs || []).length) confidence += 0.1;
  if ((input.exactTerms || []).length) confidence += 0.1;
  if (businessTerms.length) confidence += 0.1;
  if (input.docType === 'identity-doc') confidence += 0.05;
  return Math.min(0.9, Number(confidence.toFixed(2)));
}

function summarize(documents) {
  const byNodeType = {};
  const byDocType = {};
  for (const doc of documents) {
    byNodeType[doc.nodeType] = (byNodeType[doc.nodeType] || 0) + 1;
    byDocType[doc.docType] = (byDocType[doc.docType] || 0) + 1;
  }
  return { documents: documents.length, byNodeType, byDocType };
}

function readJson(file) {
  if (!fs.existsSync(file)) throw new Error(`Missing required file: ${file}`);
  return JSON.parse(fs.readFileSync(file, 'utf8'));
}

function readJsonIfExists(file) {
  return fs.existsSync(file) ? JSON.parse(fs.readFileSync(file, 'utf8')) : null;
}

function groupBy(items, getKey) {
  const result = new Map();
  for (const item of items || []) {
    const key = getKey(item);
    if (!key) continue;
    if (!result.has(key)) result.set(key, []);
    result.get(key).push(item);
  }
  return result;
}

function addToMapList(map, key, value) {
  if (!key) return;
  if (!map.has(key)) map.set(key, []);
  map.get(key).push(value);
}

function unique(values) {
  return [...new Set(values)];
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

function flatMap(values, fn) {
  return (values || []).flatMap(value => fn(value));
}

function compact(values) {
  return (values || []).filter(value => value !== null && value !== undefined && String(value).trim() !== '');
}

function shorten(value) {
  const text = String(value || '').replace(/\s+/g, ' ').trim();
  return text.length > 500 ? `${text.slice(0, 500)}...` : text;
}

if (require.main === module) {
  main();
}

module.exports = {
  buildContext,
  buildEndpointDocs,
  buildMethodDocs,
  buildConfigDocs,
  buildTableDocs,
  buildExternalApiDocs,
  buildMethodFactDocs,
  buildDependencyDocs
};
