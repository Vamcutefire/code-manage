#!/usr/bin/env node

const fs = require('fs');
const path = require('path');
const { querySemanticDocuments } = require('./query-semantic-documents');

function evalSemanticRecall(projectDir, options = {}) {
  const file = path.join(projectDir, '.ai-knowledge', 'recall_eval_queries.json');
  const evalSet = readJson(file);
  const topK = Number(options.topK || 10);
  const cases = (evalSet.queries || []).map(item => {
    const result = querySemanticDocuments(projectDir, item.query, { limit: topK });
    const expected = item.expectedNodes || [];
    const matched = expected.filter(node => result.hits.some(hit => matchesExpected(hit, node)));
    return {
      query: item.query,
      intent: item.intent,
      expectedNodes: expected,
      matchedNodes: matched,
      status: expected.length === 0 ? 'NEEDS_EXPECTED_NODES' : matched.length === expected.length ? 'PASS' : 'MISS',
      topHits: result.hits.map(hit => ({
        score: hit.score,
        nodeId: hit.nodeId,
        nodeType: hit.nodeType,
        docType: hit.docType,
        title: hit.title,
        reasons: hit.reasons
      }))
    };
  });
  const scored = cases.filter(item => item.status !== 'NEEDS_EXPECTED_NODES');
  const passed = scored.filter(item => item.status === 'PASS').length;
  return {
    schemaVersion: '0.1.0',
    generatedAt: new Date().toISOString(),
    topK,
    summary: {
      total: cases.length,
      scored: scored.length,
      passed,
      missed: scored.length - passed,
      needsExpectedNodes: cases.length - scored.length,
      passRate: scored.length ? Number((passed / scored.length).toFixed(3)) : null
    },
    cases
  };
}

function matchesExpected(hit, expected) {
  const text = `${hit.nodeId || ''} ${hit.title || ''} ${hit.docId || ''}`.toLowerCase();
  return text.includes(String(expected || '').toLowerCase());
}

function saveEvalResult(projectDir, result) {
  const file = path.join(projectDir, '.ai-knowledge', 'semantic_recall_eval_result.json');
  fs.writeFileSync(file, `${JSON.stringify(result, null, 2)}\n`);
  return file;
}

function readJson(file) {
  if (!fs.existsSync(file)) throw new Error(`Missing required file: ${file}`);
  return JSON.parse(fs.readFileSync(file, 'utf8'));
}

if (require.main === module) {
  const projectDir = process.argv[2] ? path.resolve(process.argv[2]) : process.cwd();
  const result = evalSemanticRecall(projectDir);
  const file = saveEvalResult(projectDir, result);
  console.log(JSON.stringify({ file, summary: result.summary }, null, 2));
}

module.exports = { evalSemanticRecall, saveEvalResult };
