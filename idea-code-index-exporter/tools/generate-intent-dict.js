#!/usr/bin/env node

const fs = require('fs');
const path = require('path');
const { extractChineseTerms } = require('./chinese-terms');

const QUERY_WORDS = new Set(['query', 'qry', 'search', 'find', 'get', 'list', 'select', 'check', 'av', 'avail', 'seat']);
const UPDATE_WORDS = new Set(['update', 'modify', 'change', 'save', 'set']);
const CREATE_WORDS = new Set(['create', 'add', 'insert', 'submit']);
const DELETE_WORDS = new Set(['delete', 'remove', 'cancel']);
const SYNC_WORDS = new Set(['sync', 'stock', 'push', 'pull']);
const NOTIFY_WORDS = new Set(['notify', 'send', 'publish']);
const REFUND_WORDS = new Set(['refund']);
const PAYMENT_WORDS = new Set(['pay', 'payment']);

function main() {
  const projectDir = process.argv[2] ? path.resolve(process.argv[2]) : process.cwd();
  const withLlm = process.argv.includes('--with-llm');
  const knowledgeDir = path.join(projectDir, '.ai-knowledge');
  const seed = readJson(path.join(projectDir, 'intent_seed.json'));
  const manual = readJsonIfExists(path.join(projectDir, 'intent_dict.manual.json'))
    || readJsonIfExists(path.join(knowledgeDir, 'intent_dict.manual.json'))
    || [];

  // LLM 增强结果（可选）
  const llmPath = path.join(knowledgeDir, 'intent_dict.llm.json');
  const llmIntents = withLlm && fs.existsSync(llmPath)
    ? normalizeExternal(readJsonIfExists(llmPath))
    : [];

  fs.mkdirSync(knowledgeDir, { recursive: true });
  const result = buildIntentDictionary({ seed, manual, llmIntents });
  const generated = buildGeneratedIntents(seed);
  const generatedOutput = {
    schemaVersion: '1.0',
    generatedAt: result.generatedAt,
    source: 'rule-generated',
    summary: summarize(generated),
    intents: generated
  };
  const sourceInfo = {
    intentSeed: 'intent_seed.json',
    manual: fs.existsSync(path.join(projectDir, 'intent_dict.manual.json'))
      ? 'intent_dict.manual.json'
      : '.ai-knowledge/intent_dict.manual.json',
    llm: withLlm && fs.existsSync(llmPath) ? '.ai-knowledge/intent_dict.llm.json' : null
  };
  const finalOutput = {
    schemaVersion: '1.0',
    generatedAt: result.generatedAt,
    source: sourceInfo,
    summary: result.summary,
    intents: result.intents
  };

  const generatedPath = path.join(knowledgeDir, 'intent_dict.generated.json');
  const finalPath = path.join(projectDir, 'intent_dict.json');
  fs.writeFileSync(generatedPath, `${JSON.stringify(generatedOutput, null, 2)}\n`);
  fs.writeFileSync(finalPath, `${JSON.stringify(finalOutput, null, 2)}\n`);
  console.log(JSON.stringify({ generatedPath, finalPath, withLlm, summary: result.summary }, null, 2));
}

function buildIntentDictionary({ seed, manual = [], llmIntents = [] }) {
  const generated = buildGeneratedIntents(seed);
  // 合并优先级: manual > llm-generated > rule-generated
  const intents = mergeAllIntents(generated, llmIntents, normalizeManual(manual));
  return {
    generatedAt: new Date().toISOString(),
    summary: summarize(intents),
    intents
  };
}

/**
 * 三级合并: rule-generated → llm-generated 覆盖 → manual 覆盖
 * - 按 methodLabel 去重：同一个入口方法，LLM 结果覆盖规则结果
 * - business 级意图（只有 llm 有）直接加入
 * - manual 覆盖同名的 generated/llm 意图
 * - rejected 的不进入最终结果
 */
function mergeAllIntents(ruleIntents, llmIntents, manualIntents) {
  const byKey = new Map();      // scope:intent → intent
  const methodToKey = new Map(); // methodLabel → scope:intent（用于按方法去重）

  // 1. 先放 rule-generated（兜底）—— 同名意图合并 entryPoints，不覆盖
  for (const intent of ruleIntents) {
    if (intent.reviewStatus === 'rejected') continue;
    const norm = normalizeIntent(intent);
    const key = intentKey(intent);
    const existing = byKey.get(key);
    if (existing) {
      // 同名意图：合并 entryPoints/synonyms/keywords，保留先到的 intent 名
      byKey.set(key, mergeIntent(existing, norm));
    } else {
      byKey.set(key, norm);
    }
    for (const m of methodLabelsOf(norm)) methodToKey.set(m, key);
  }

  // 2. 用 llm-generated 覆盖：同 methodLabel 的 rule 意图被移除
  for (const intent of llmIntents) {
    if (!intent || intent.reviewStatus === 'rejected') continue;
    const norm = normalizeIntent(intent);
    const methods = methodLabelsOf(norm);
    // 移除被 LLM 覆盖的 rule 意图
    for (const m of methods) {
      const oldKey = methodToKey.get(m);
      if (oldKey) {
        const old = byKey.get(oldKey);
        if (old && old.source === 'rule-generated') {
          byKey.delete(oldKey);
        }
      }
      methodToKey.set(m, intentKey(norm));
    }
    byKey.set(intentKey(norm), norm);
  }

  // 3. 用 manual 覆盖
  for (const intent of manualIntents) {
    if (!intent || intent.reviewStatus === 'rejected') {
      byKey.delete(intentKey(intent));
      continue;
    }
    const key = intentKey(intent);
    const existing = byKey.get(key);
    if (existing) {
      byKey.set(key, mergeIntent(existing, intent));
    } else {
      byKey.set(key, normalizeIntent({
        ...intent,
        source: intent.source || 'manual',
        reviewStatus: intent.reviewStatus || 'reviewed'
      }));
    }
  }

  return Array.from(byKey.values()).sort(compareIntent);
}

/** 提取意图的所有 entryPoints methodLabel */
function methodLabelsOf(intent) {
  return (intent.entryPoints || [])
    .map(ep => ep.methodLabel)
    .filter(Boolean);
}

/** 规范化外部文件（intent_dict.llm.json）的 intents 字段 */
function normalizeExternal(data) {
  if (!data) return [];
  if (Array.isArray(data)) return data;
  if (Array.isArray(data.intents)) return data.intents;
  return [];
}

function buildGeneratedIntents(seed) {
  return (seed.entries || [])
    .filter(entry => entry && entry.methodLabel)
    .map(entry => {
      const intentName = inferIntentName(entry);
      // intent name 里的中文词自动进入 keywords，确保意图名能被反向匹配
      const intentChineseTerms = extractChineseTerms(intentName);
      const tokenHints = entry.tokenHints || tokenizeEntry(entry);
      return normalizeIntent({
        intent: intentName,
        intentType: inferIntentType(entry),
        scope: entry.entryType === 'endpoint' ? 'endpoint' : 'internal',
        synonyms: inferSynonyms(entry),
        keywords: unique([...intentChineseTerms, ...compact(tokenHints)]).slice(0, 16),
        entryPoints: [entryPointFor(entry)],
        relatedTables: unique(entry.relatedTables || []),
        relatedConfigs: unique(entry.relatedConfigs || []),
        source: 'rule-generated',
        reviewStatus: 'unreviewed'
      });
    });
}

function mergeManualIntents(generated, manual) {
  const byKey = new Map();
  for (const intent of generated) {
    if (intent.reviewStatus === 'rejected') {
      continue;
    }
    byKey.set(intentKey(intent), normalizeIntent(intent));
  }
  for (const intent of manual) {
    if (!intent || intent.reviewStatus === 'rejected') {
      byKey.delete(intentKey(intent));
      continue;
    }
    const key = intentKey(intent);
    const existing = byKey.get(key);
    if (existing && intent.source !== 'manual') {
      byKey.set(key, mergeIntent(existing, intent));
    } else {
      byKey.set(key, normalizeIntent({
        ...intent,
        source: intent.source || 'manual',
        reviewStatus: intent.reviewStatus || 'reviewed'
      }));
    }
  }
  return Array.from(byKey.values()).sort(compareIntent);
}

function mergeIntent(base, addition) {
  return normalizeIntent({
    ...base,
    synonyms: unique([...(base.synonyms || []), ...(addition.synonyms || [])]),
    keywords: unique([...(base.keywords || []), ...(addition.keywords || [])]),
    entryPoints: uniqueEntryPoints([...(base.entryPoints || []), ...(addition.entryPoints || [])]),
    relatedTables: unique([...(base.relatedTables || []), ...(addition.relatedTables || [])]),
    relatedConfigs: unique([...(base.relatedConfigs || []), ...(addition.relatedConfigs || [])]),
    source: addition.source || base.source,
    reviewStatus: addition.reviewStatus || base.reviewStatus
  });
}

function normalizeManual(manual) {
  if (Array.isArray(manual)) {
    return manual;
  }
  if (Array.isArray(manual.intents)) {
    return manual.intents;
  }
  return [];
}

function normalizeIntent(intent) {
  return {
    intent: intent.intent,
    intentType: intent.intentType || 'UNKNOWN',
    scope: intent.scope || 'endpoint',
    synonyms: unique(intent.synonyms || []),
    keywords: unique(intent.keywords || []),
    entryPoints: uniqueEntryPoints(intent.entryPoints || []),
    relatedTables: unique(intent.relatedTables || []),
    relatedConfigs: unique(intent.relatedConfigs || []),
    source: intent.source || 'rule-generated',
    reviewStatus: intent.reviewStatus || 'unreviewed'
  };
}

function entryPointFor(entry) {
  return {
    methodLabel: entry.methodLabel,
    endpoint: entry.endpoint || null,
    entryType: entry.entryType || 'service',
    role: entry.entryType === 'endpoint' ? '主入口' : '相关入口',
    confidence: confidenceFor(entry),
    evidence: unique(compact(entry.evidenceSources || evidenceFor(entry)))
  };
}

function inferIntentName(entry) {
  const javadoc = cleanText(entry.javadoc);
  if (javadoc) {
    // 用句号、分号、换行分隔取第一段（保留逗号，避免 "余位查询,实时" 和 "余位查询" 碰撞）
    const first = javadoc.split(/[。；;.\n\r]/).map(item => item.trim()).find(Boolean);
    if (first && first.length <= 24) {
      return first.includes('接口') ? first : `${first}接口`;
    }
  }
  // fallback：用方法名英文拆分，不猜测中文业务词
  const name = splitIdentifier(entry.methodName || methodNameFromLabel(entry.methodLabel)).join(' ');
  return entry.entryType === 'endpoint' ? `${name || 'unknown'} 接口` : (name || entry.methodLabel);
}

function inferIntentType(entry) {
  const tokens = new Set(tokenizeEntry(entry));
  if (hasAny(tokens, REFUND_WORDS)) return 'REFUND';
  if (hasAny(tokens, PAYMENT_WORDS)) return 'PAYMENT';
  if (hasAny(tokens, SYNC_WORDS)) return 'SYNC';
  if (hasAny(tokens, NOTIFY_WORDS)) return 'NOTIFY';
  if (hasAny(tokens, DELETE_WORDS)) return 'DELETE';
  if (hasAny(tokens, CREATE_WORDS)) return 'CREATE';
  if (hasAny(tokens, UPDATE_WORDS)) return 'UPDATE';
  if (hasAny(tokens, QUERY_WORDS)) return 'QUERY';
  const httpMethod = (entry.httpMethod || '').toUpperCase();
  if (httpMethod === 'GET') return 'QUERY';
  if (httpMethod === 'DELETE') return 'DELETE';
  if (['POST', 'PUT', 'PATCH'].includes(httpMethod)) return 'UPDATE';
  return 'UNKNOWN';
}

function inferSynonyms(entry) {
  // 直接从 javadoc 提取中文短语作为 synonyms，不做任何英文→中文映射
  const javadocTerms = extractChineseTerms(entry.javadoc);

  // 从方法名拆分出英文 token，保留有区分度的英文词作为 synonyms（不做翻译）
  const genericEnglish = new Set(['get', 'set', 'query', 'find', 'check', 'update',
    'create', 'delete', 'list', 'select', 'save', 'add', 'remove', 'cancel',
    'send', 'publish', 'notify', 'pay', 'sync', 'push', 'pull']);
  const methodTokens = splitIdentifier(entry.methodName || '')
    .filter(t => t.length > 2 && !genericEnglish.has(t.toLowerCase()));

  // 从 endpoint path 提取路径段作为 synonyms
  const pathSegments = (entry.path || '').split('/').filter(s => s.length > 2);

  return unique([...javadocTerms, ...methodTokens, ...pathSegments]);
}

function confidenceFor(entry) {
  let score = 0.45;
  if (entry.entryType === 'endpoint') score += 0.18;
  if (cleanText(entry.javadoc)) score += 0.14;
  if ((entry.parameterTypes || []).length) score += 0.08;
  if ((entry.calledMethods || []).length) score += 0.08;
  if ((entry.relatedTables || []).length) score += 0.04;
  return Math.min(0.92, Number(score.toFixed(2)));
}

function evidenceFor(entry) {
  return [
    entry.endpoint ? 'endpoint' : null,
    entry.className ? 'className' : null,
    entry.methodName ? 'methodName' : null,
    cleanText(entry.javadoc) ? 'javadoc' : null,
    (entry.annotations || []).length ? 'annotations' : null,
    (entry.parameterTypes || []).length ? 'parameterTypes' : null,
    entry.returnType ? 'returnType' : null,
    (entry.calledMethods || []).length ? 'calledMethods' : null,
    (entry.relatedTables || []).length ? 'relatedTables' : null,
    (entry.relatedConfigs || []).length ? 'relatedConfigs' : null
  ];
}

function tokenizeEntry(entry) {
  return unique(compact([
    ...(entry.tokenHints || []),
    ...splitIdentifier(entry.className || ''),
    ...splitIdentifier(entry.methodName || ''),
    ...splitIdentifier(entry.path || ''),
    ...splitIdentifier(entry.endpoint || ''),
    ...(entry.parameterTypes || []).flatMap(splitIdentifier),
    ...(entry.returnType ? splitIdentifier(entry.returnType) : [])
  ])).map(item => item.toLowerCase());
}

function splitIdentifier(value) {
  return String(value || '')
    .replace(/([a-z0-9])([A-Z])/g, '$1 $2')
    .split(/[^A-Za-z0-9\u4e00-\u9fa5]+/)
    .map(item => item.trim())
    .filter(item => item.length > 1);
}

function methodNameFromLabel(methodLabel) {
  const hash = String(methodLabel || '').lastIndexOf('#');
  if (hash < 0) {
    return methodLabel || '';
  }
  const tail = methodLabel.substring(hash + 1);
  const paren = tail.indexOf('(');
  return paren < 0 ? tail : tail.substring(0, paren);
}

function summarize(intents) {
  const byScope = {};
  const byType = {};
  for (const intent of intents) {
    byScope[intent.scope] = (byScope[intent.scope] || 0) + 1;
    byType[intent.intentType] = (byType[intent.intentType] || 0) + 1;
  }
  return {
    intents: intents.length,
    byScope,
    byType
  };
}

function intentKey(intent) {
  return `${intent.scope || 'endpoint'}:${intent.intent || ''}`;
}

function compareIntent(left, right) {
  return intentKey(left).localeCompare(intentKey(right), 'zh-Hans-CN');
}

function uniqueEntryPoints(points) {
  const result = [];
  const seen = new Set();
  for (const point of points) {
    if (!point || !point.methodLabel) {
      continue;
    }
    const key = `${point.methodLabel}|${point.endpoint || ''}`;
    if (seen.has(key)) {
      continue;
    }
    seen.add(key);
    result.push({
      methodLabel: point.methodLabel,
      endpoint: point.endpoint || null,
      entryType: point.entryType || 'service',
      role: point.role || '相关入口',
      confidence: typeof point.confidence === 'number' ? point.confidence : 0.5,
      evidence: unique(point.evidence || [])
    });
  }
  return result;
}

function hasAny(tokens, candidates) {
  for (const candidate of candidates) {
    if (tokens.has(candidate)) {
      return true;
    }
  }
  return false;
}

function unique(values) {
  const result = [];
  const seen = new Set();
  for (const value of values || []) {
    const normalized = typeof value === 'string' ? value.trim() : value;
    if (normalized == null || normalized === '' || seen.has(normalized)) {
      continue;
    }
    seen.add(normalized);
    result.push(normalized);
  }
  return result;
}

function compact(values) {
  return (values || []).filter(value => value != null && value !== '');
}

function cleanText(value) {
  return String(value || '').replace(/\s+/g, ' ').trim();
}

function readJson(file) {
  return JSON.parse(fs.readFileSync(file, 'utf8'));
}

function readJsonIfExists(file) {
  if (!fs.existsSync(file)) {
    return null;
  }
  return readJson(file);
}

if (require.main === module) {
  main();
}

module.exports = {
  buildGeneratedIntents,
  mergeManualIntents,
  buildIntentDictionary
};
