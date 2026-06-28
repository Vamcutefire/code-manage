#!/usr/bin/env node

const fs = require('fs');
const path = require('path');
const { buildRagContext } = require('./build-rag-context');

function writeRequirementCase(projectDir, query, options = {}) {
  const context = buildRagContext(projectDir, query, options);
  const id = options.id || `REQ-${datePart()}-${shortHash(query)}`;
  const caseFile = path.join(projectDir, '.ai-knowledge', 'requirement_cases', `${id}.json`);
  const impactFile = path.join(projectDir, '.ai-knowledge', 'impact_reports', `${id}-impact.json`);
  fs.mkdirSync(path.dirname(caseFile), { recursive: true });
  fs.mkdirSync(path.dirname(impactFile), { recursive: true });

  const requirementCase = {
    schemaVersion: '0.1.0',
    requirementId: id,
    createdAt: new Date().toISOString(),
    rawRequirement: query,
    intent: context.inferredIntent,
    targets: context.matchedNodes.slice(0, 10),
    confirmedContext: {
      entrypoints: context.context.entrypoints,
      importantMethods: context.context.methods.slice(0, 60).map(method => ({
        id: method.id,
        file: method.file,
        startLine: method.startLine,
        endLine: method.endLine
      })),
      configs: context.context.configs.map(config => ({ key: config.key, value: config.value, file: config.file })),
      tables: context.context.tables.map(table => ({ name: table.name, sources: table.sources })),
      dataResources: context.context.dataResources,
      externalApis: context.context.externalApis.map(api => ({ target: api.target, source: api.source, caller: api.caller, file: api.file, line: api.line })),
      methodFacts: context.context.methodFacts.map(fact => ({ type: fact.type, subtype: fact.subtype, name: fact.name, ownerMethod: fact.ownerMethod, evidence: fact.evidence }))
    },
    humanReview: {
      status: 'pending',
      confirmed: [],
      rejected: [],
      missing: [],
      notes: ''
    },
    unknowns: context.context.unknowns
  };

  const impactReport = {
    schemaVersion: '0.1.0',
    requirementId: id,
    createdAt: new Date().toISOString(),
    query,
    riskLevel: inferRiskLevel(context),
    impactedEntrypoints: context.context.entrypoints,
    impactedClasses: context.context.classes.map(klass => ({ name: klass.name, file: klass.file, methodCount: klass.methods.length })),
    impactedMethods: context.context.methods.map(method => ({ id: method.id, file: method.file, startLine: method.startLine })),
    impactedConfigs: context.context.configs,
    impactedTables: context.context.tables,
    impactedDataResources: context.context.dataResources,
    impactedExternalApis: context.context.externalApis,
    impactedMethodFacts: context.context.methodFacts,
    impactedDependencies: context.context.dependencies,
    unknowns: context.context.unknowns,
    reviewChecklist: [
      '确认入口接口是否完整',
      '确认配置项和值是否符合当前环境',
      '确认数据库表/Redis/MQ 是否完整',
      '确认外部接口是否为真实业务下游，而不是底层 HTTP wrapper',
      '确认异步链路是否影响主流程',
      '确认 DTO/契约是否有变更风险'
    ]
  };

  fs.writeFileSync(caseFile, `${JSON.stringify(requirementCase, null, 2)}\n`);
  fs.writeFileSync(impactFile, `${JSON.stringify(impactReport, null, 2)}\n`);
  return { requirementId: id, caseFile, impactFile, summary: summarize(requirementCase, impactReport) };
}

function inferRiskLevel(context) {
  const c = context.context;
  if (c.externalApis.length > 0 && c.tables.length > 0 && c.configs.length > 0) return 'high';
  if (c.externalApis.length > 0 || c.tables.length > 0 || c.dataResources.length > 0) return 'medium';
  return 'low';
}

function summarize(requirementCase, impactReport) {
  return {
    intent: requirementCase.intent,
    entrypoints: impactReport.impactedEntrypoints.length,
    classes: impactReport.impactedClasses.length,
    methods: impactReport.impactedMethods.length,
    configs: impactReport.impactedConfigs.length,
    tables: impactReport.impactedTables.length,
    externalApis: impactReport.impactedExternalApis.length,
    riskLevel: impactReport.riskLevel
  };
}

function datePart() {
  return new Date().toISOString().slice(0, 10).replace(/-/g, '');
}

function shortHash(value) {
  let hash = 0;
  for (const ch of String(value || '')) hash = ((hash << 5) - hash + ch.charCodeAt(0)) | 0;
  return Math.abs(hash).toString(36).slice(0, 6);
}

if (require.main === module) {
  const projectDir = process.argv[2] ? path.resolve(process.argv[2]) : process.cwd();
  const query = process.argv.slice(3).join(' ');
  if (!query) {
    console.error('Usage: node tools/write-requirement-case.js <projectDir> <query>');
    process.exit(1);
  }
  console.log(JSON.stringify(writeRequirementCase(projectDir, query), null, 2));
}

module.exports = { writeRequirementCase };
