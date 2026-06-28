#!/usr/bin/env node

const fs = require('fs');
const path = require('path');

function querySemanticDocuments(projectDir, query, options = {}) {
  const knowledgeDir = path.join(projectDir, '.ai-knowledge');
  const semantic = readJson(path.join(knowledgeDir, 'semantic_documents.json'));
  const limit = Number(options.limit || 10);
  const terms = queryTerms(query);
  const intent = inferIntent(query);
  const scored = (semantic.documents || [])
    .map(doc => scoreDocument(doc, query, terms, intent))
    .filter(hit => hit.score > 0)
    .sort((a, b) => b.score - a.score)
    .slice(0, limit);
  return {
    query,
    inferredIntent: intent,
    totalDocuments: semantic.documents?.length || 0,
    hits: scored
  };
}

function scoreDocument(doc, rawQuery, terms, intent) {
  const lowerQuery = normalize(rawQuery);
  const reasons = [];
  let score = 0;

  score += scoreTerms(doc.exactTerms, terms, 12, reasons, 'exactTerms');
  score += scoreTerms(doc.businessTerms, terms, 8, reasons, 'businessTerms');
  score += scoreTerms(doc.relationTerms, terms, 6, reasons, 'relationTerms');
  score += scoreTerms(doc.technicalTerms, terms, 4, reasons, 'technicalTerms');
  score += scoreTerms(doc.questionExamples, terms, 5, reasons, 'questionExamples');

  if (intent && (doc.intentTags || []).includes(intent)) {
    score += 18;
    reasons.push(`intentTags:${intent}`);
  }
  for (const signal of riskSignalsForQuery(rawQuery)) {
    if ((doc.riskSignals || []).includes(signal)) {
      score += 8;
      reasons.push(`riskSignals:${signal}`);
    }
  }

  const search = normalize(doc.searchText || '');
  if (lowerQuery && search.includes(lowerQuery)) {
    score += 25;
    reasons.push('searchText:exact-query');
  }
  for (const term of terms) {
    if (term.length >= 2 && search.includes(term)) {
      score += Math.min(4, term.length);
    }
  }

  if (doc.nodeType === 'Endpoint' && /接口|响应|耗时|时长|慢|超时|path|url/i.test(rawQuery)) score += 5;
  if (doc.nodeType === 'Table' && /表|库|数据库|写入|读取|谁写|落库/i.test(rawQuery)) score += 5;
  if (doc.nodeType === 'ConfigKey' && /配置|开关|影响|disabled|enable/i.test(rawQuery)) score += 5;
  if (doc.nodeType === 'ExternalApi' && /外部|接口|rpc|http|调用|超时/i.test(rawQuery)) score += 5;

  return {
    score,
    docId: doc.docId,
    nodeId: doc.nodeId,
    nodeType: doc.nodeType,
    docType: doc.docType,
    title: doc.title,
    intentTags: doc.intentTags || [],
    riskSignals: doc.riskSignals || [],
    confidence: doc.confidence,
    reasons: unique(reasons).slice(0, 12),
    evidenceRefs: doc.evidenceRefs || []
  };
}

function scoreTerms(values, terms, weight, reasons, bucket) {
  let score = 0;
  const normalized = (values || []).map(normalize).filter(Boolean);
  for (const term of terms) {
    for (const value of normalized) {
      if (value === term) {
        score += weight * 1.5;
        reasons.push(`${bucket}:${term}`);
        break;
      }
      if (term.length >= 2 && value.includes(term)) {
        score += weight;
        reasons.push(`${bucket}:${term}`);
        break;
      }
    }
  }
  return score;
}

function inferIntent(query) {
  const text = normalize(query);
  if (/慢|耗时|响应时长|响应时间|超时|性能|latency|timeout|slow/.test(text)) return 'performance-analysis';
  if (/哪里调用|谁调用|调用方|上游|从哪来/.test(text)) return 'trace-call-chain';
  if (/影响|改.*影响|变更|修改/.test(text)) return 'impact-analysis';
  if (/配置|开关|disabled|enabled|properties/.test(text)) return 'config-impact';
  if (/表|库|数据库|写入|读取|落库|redis|key|缓存|mq|topic/.test(text)) return 'data-lineage';
  if (/外部|rpc|http|下游|第三方/.test(text)) return 'external-dependency-analysis';
  return null;
}

function riskSignalsForQuery(query) {
  const text = normalize(query);
  const result = [];
  if (/慢|耗时|响应|超时|外部|rpc|http/.test(text)) result.push('calls-external-api');
  if (/表|库|数据库|sql|mapper|写入|读取|落库/.test(text)) result.push('uses-database');
  if (/redis|缓存|cache|key/.test(text)) result.push('uses-redis');
  if (/mq|topic|消息|队列/.test(text)) result.push('uses-mq');
  if (/异步|线程池|submit|execute/.test(text)) result.push('has-async');
  if (/配置|开关|disabled|enabled/.test(text)) result.push('reads-config');
  return result;
}

function queryTerms(query) {
  const text = String(query || '');
  return unique([
    normalize(text),
    ...text.split(/[\s,;:()#<>.[\]{}"'`/\\|-]+/).map(normalize),
    ...text.replace(/([a-z0-9])([A-Z])/g, '$1 $2').split(/\s+/).map(normalize),
    ...text.split('_').map(normalize)
  ]).filter(term => term.length >= 2);
}

function normalize(value) {
  return String(value || '').trim().toLowerCase();
}

function readJson(file) {
  if (!fs.existsSync(file)) throw new Error(`Missing required file: ${file}`);
  return JSON.parse(fs.readFileSync(file, 'utf8'));
}

function unique(values) {
  return [...new Set(values)];
}

if (require.main === module) {
  const projectDir = process.argv[2] ? path.resolve(process.argv[2]) : process.cwd();
  const query = process.argv.slice(3).join(' ');
  if (!query) {
    console.error('Usage: node tools/query-semantic-documents.js <projectDir> <query>');
    process.exit(1);
  }
  console.log(JSON.stringify(querySemanticDocuments(projectDir, query, { limit: 10 }), null, 2));
}

module.exports = { querySemanticDocuments, inferIntent };
