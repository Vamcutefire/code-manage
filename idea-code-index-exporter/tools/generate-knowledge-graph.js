#!/usr/bin/env node

/**
 * @deprecated 此脚本已被 IDEA 插件 KnowledgeGraphExporter.java 取代。
 * IDEA 插件版支持更丰富的节点类型（Parameter/Field/Annotation/SemanticTag 等）和节点 properties。
 * 请直接在 IDEA 中运行 Tools → Export Code Index 导出 knowledge_graph.json。
 */const fs = require('fs');
const path = require('path');
const { buildKnowledgeGraph } = require('./knowledge-graph-builder');

function usage() {
  console.error('Usage: node tools/generate-knowledge-graph.js <code_index.json> <system_index.json> <knowledge_graph.json>');
  process.exit(2);
}

const [codePath, systemPath, outputPath] = process.argv.slice(2);
if (!codePath || !systemPath || !outputPath) usage();

const codeIndex = JSON.parse(fs.readFileSync(codePath, 'utf8'));
const systemIndex = JSON.parse(fs.readFileSync(systemPath, 'utf8'));
const graph = buildKnowledgeGraph(codeIndex, systemIndex);

fs.mkdirSync(path.dirname(outputPath), { recursive: true });
fs.writeFileSync(outputPath, JSON.stringify(graph, null, 2));
console.log(JSON.stringify({ outputPath, summary: graph.summary }, null, 2));
