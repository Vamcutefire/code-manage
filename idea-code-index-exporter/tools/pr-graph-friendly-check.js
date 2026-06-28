#!/usr/bin/env node

const fs = require('fs');
const path = require('path');

function checkProject(projectDir, options = {}) {
  const files = listJavaFiles(path.join(projectDir, 'src')).filter(file => !/\/target\//.test(file));
  const findings = [];
  for (const file of files) {
    const text = fs.readFileSync(file, 'utf8');
    findings.push(...checkFile(projectDir, file, text));
  }
  const result = {
    schemaVersion: '0.1.0',
    generatedAt: new Date().toISOString(),
    projectDir,
    summary: summarize(findings),
    findings
  };
  if (options.write) {
    const out = path.join(projectDir, '.ai-knowledge', 'pr_graph_friendly_check.json');
    fs.mkdirSync(path.dirname(out), { recursive: true });
    fs.writeFileSync(out, `${JSON.stringify(result, null, 2)}\n`);
    result.outputFile = out;
  }
  return result;
}

function checkFile(projectDir, file, text) {
  const rel = path.relative(projectDir, file);
  const lines = text.split(/\r?\n/);
  const findings = [];
  const isClientLike = /Client|Adapter|Gateway|Connector|Feign|Rpc|Rest/i.test(path.basename(file));
  const isController = /@RestController|@Controller/.test(text);

  for (let i = 0; i < lines.length; i++) {
    const line = lines[i];
    const lineNo = i + 1;

    if (/@(?:RequestMapping|GetMapping|PostMapping|PutMapping|DeleteMapping|PatchMapping)\s*\([^"'{]*(?:\+|Path|Url|URI|build)/.test(line)) {
      findings.push(finding('P1', rel, lineNo, '动态接口路径不利于图谱识别', '入口路径应使用字面量或稳定常量，否则 Endpoint 节点无法稳定生成。', '使用明确 path 常量或字面量，并保证插件能解析。'));
    }

    if (isController && /\b(?:Map<String,\s*Object>|JSONObject|Object)\b/.test(line)) {
      findings.push(finding('P1', rel, lineNo, '接口边界使用弱类型', 'Controller 出入参使用 Map/Object/JSONObject 会导致 DTO 字段级契约和影响分析缺失。', '定义明确 Request/Response DTO。'));
    }

    if (!isClientLike && /\b(RestTemplate|HttpClient|CloseableHttpClient|OkHttpClient|TuniuRestClient)\b/.test(line)) {
      findings.push(finding('P2', rel, lineNo, '外部调用散落在非 Client/Adapter 类', '外部调用应集中封装，否则跨系统契约和性能风险难以稳定归类。', '抽取 XxxClient/XxxAdapter，并在业务服务中调用该封装。'));
    }

    if (/\b(?:getProperty|getBoolean|getInt|getLong|getString)\s*\(\s*"[^"]+\.[^"]+"/.test(line)) {
      findings.push(finding('P2', rel, lineNo, '裸字符串读取配置', '配置 key 散落会降低配置影响分析准确性。', '使用 @ConfigurationProperties 或集中 ConfigKeys 常量。'));
    }

    if (/\b(redisTemplate|jedis|redisson|cache)\b.*(\+|String\.format|MessageFormat)/i.test(line)) {
      findings.push(finding('P2', rel, lineNo, 'Redis/缓存 key 动态拼接缺少模板', '动态图谱难以还原 Redis key 格式和运行时字段来源。', '把 key 模板集中到 RedisKeys 或 KeyBuilder，并保留占位符语义。'));
    }

    if (/\b(?:send|convertAndSend|publish)\s*\(.*(\+|String\.format)/.test(line)) {
      findings.push(finding('P2', rel, lineNo, 'MQ topic 动态拼接', 'MQ topic 动态拼接会导致跨系统发布/消费关系无法稳定匹配。', '使用 MqTopics 常量或明确 Topic 枚举。'));
    }

    if (/\b(?:new Thread|CompletableFuture\.runAsync|CompletableFuture\.supplyAsync|executor\.submit|executor\.execute)\b/.test(line)) {
      findings.push(finding('P2', rel, lineNo, '异步目标可能无法静态关联', '匿名异步或直接 submit 容易让调用链断裂。', '使用明确 @Async 方法、命名 Handler，或保留可识别的目标方法。'));
    }
  }

  return findings;
}

function finding(priority, file, line, title, reason, suggestion) {
  return { priority, file, line, title, reason, suggestion };
}

function summarize(findings) {
  const byPriority = {};
  for (const item of findings) byPriority[item.priority] = (byPriority[item.priority] || 0) + 1;
  return {
    findings: findings.length,
    byPriority,
    pass: findings.filter(item => item.priority === 'P1').length === 0
  };
}

function listJavaFiles(dir) {
  if (!fs.existsSync(dir)) return [];
  const result = [];
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) result.push(...listJavaFiles(full));
    else if (entry.isFile() && entry.name.endsWith('.java')) result.push(full);
  }
  return result;
}

if (require.main === module) {
  const projectDir = process.argv[2] ? path.resolve(process.argv[2]) : process.cwd();
  const write = process.argv.includes('--write');
  const result = checkProject(projectDir, { write });
  console.log(JSON.stringify({
    outputFile: result.outputFile || null,
    summary: result.summary,
    sampleFindings: result.findings.slice(0, 20)
  }, null, 2));
}

module.exports = { checkProject };
