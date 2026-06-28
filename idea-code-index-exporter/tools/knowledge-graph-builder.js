(function (root, factory) {

/**
 * @deprecated 此脚本已被 IDEA 插件 KnowledgeGraphExporter.java 取代。
 * IDEA 插件版支持更丰富的节点类型（Parameter/Field/Annotation/SemanticTag 等）和节点 properties。
 * 请直接在 IDEA 中运行 Tools → Export Code Index 导出 knowledge_graph.json。
 */  if (typeof module === 'object' && module.exports) {
    module.exports = factory();
  } else {
    root.KnowledgeGraphBuilder = factory();
  }
})(typeof globalThis !== 'undefined' ? globalThis : this, function () {
  function buildKnowledgeGraph(codeIndex, systemIndex, options = {}) {
    const nodes = [];
    const edges = [];
    const nodeIds = new Set();
    const edgeIds = new Set();
    const methods = flattenMethods(codeIndex);
    const methodIds = new Set(methods.map(method => method.id));
    const projectId = nodeId('Project', codeIndex?.projectName || systemIndex?.projectName || 'unknown-project');

    addNode(nodes, nodeIds, {
      id: projectId,
      type: 'Project',
      label: codeIndex?.projectName || systemIndex?.projectName || 'unknown-project',
      properties: {
        basePath: systemIndex?.projectBasePath || codeIndex?.projectBasePath || null,
        version: systemIndex?.source?.projectVersion || null,
        branch: systemIndex?.source?.gitBranch || null,
        commit: systemIndex?.source?.gitShortCommit || systemIndex?.source?.gitCommit || null
      }
    });

    for (const file of codeIndex?.files || []) {
      const fileId = nodeId('File', file.path);
      addNode(nodes, nodeIds, { id: fileId, type: 'File', label: file.path, properties: { path: file.path } });
      addEdge(edges, edgeIds, projectId, fileId, 'CONTAINS_FILE', {});
      for (const klass of file.classes || []) {
        walkClass(klass, file, (classNode, method) => {
          const classId = nodeId('Class', classNode.qualifiedName || classNode.id || classNode.name);
          addNode(nodes, nodeIds, {
            id: classId,
            type: 'Class',
            label: classNode.qualifiedName || classNode.id || classNode.name,
            properties: { file: file.path, extends: classNode.extends || [], implements: classNode.implements || [] }
          });
          addEdge(edges, edgeIds, fileId, classId, 'CONTAINS_CLASS', {});
          if (!method) return;
          const methodNodeId = nodeId('Method', method.id);
          addNode(nodes, nodeIds, {
            id: methodNodeId,
            type: 'Method',
            label: method.id,
            properties: {
              name: method.name,
              signature: method.signature,
              file: method.file || file.path,
              startLine: method.startLine,
              endLine: method.endLine,
              parameters: method.parameters || []
            }
          });
          addEdge(edges, edgeIds, classId, methodNodeId, 'CONTAINS_METHOD', {});
        });
      }
    }

    for (const method of methods) {
      const from = nodeId('Method', method.id);
      for (const call of method.calls || []) {
        if (call.targetMethod && methodIds.has(call.targetMethod)) {
          addEdge(edges, edgeIds, from, nodeId('Method', call.targetMethod), 'CALLS', {
            methodName: call.methodName,
            line: call.line,
            confidence: call.confidence,
            source: call.source || 'psi-resolved'
          });
        } else if (inferAsyncDispatchTarget(call, methods)) {
          const asyncTarget = inferAsyncDispatchTarget(call, methods);
          addEdge(edges, edgeIds, from, nodeId('Method', asyncTarget), 'ASYNC_DISPATCH', {
            methodName: call.methodName,
            qualifier: call.qualifier,
            line: call.line,
            confidence: 0.72,
            source: 'async-handler-convention'
          });
        } else if (isExternalCodeCall(call, methodIds, options)) {
          const target = call.targetMethod || call.methodName || 'unknown-external-call';
          const externalId = nodeId('ExternalApi', target);
          addNode(nodes, nodeIds, {
            id: externalId,
            type: 'ExternalApi',
            label: target,
            properties: {
              target,
              source: externalSourceForCall(target, call),
              callMethod: target,
              urlKnown: false,
              reason: 'project-external method resolved by IDEA PSI; concrete URL is not visible in project'
            }
          });
          addEdge(edges, edgeIds, from, externalId, externalEdgeType(target, call), {
            methodName: call.methodName,
            qualifier: call.qualifier,
            line: call.line,
            confidence: call.confidence ?? 0.7,
            source: call.source || 'psi-resolved-external'
          });
        } else if (!call.targetMethod) {
          const unknownId = nodeId('UnknownValue', `${method.id}:${call.methodName}:${call.line || ''}`);
          addNode(nodes, nodeIds, {
            id: unknownId,
            type: 'UnknownValue',
            label: call.methodName || 'unresolved-call',
            properties: { source: 'unresolved-call', file: method.file, line: call.line, reason: 'IDEA PSI did not resolve this call target' }
          });
          addEdge(edges, edgeIds, from, unknownId, 'HAS_UNKNOWN_VALUE', { methodName: call.methodName, line: call.line });
        }
      }
    }

    for (const endpoint of systemIndex?.endpoints || []) {
      const id = nodeId('Endpoint', endpoint.id || `${endpoint.method} ${endpoint.path}`);
      addNode(nodes, nodeIds, { id, type: 'Endpoint', label: `${endpoint.method || ''} ${endpoint.path || ''}`, properties: endpoint });
      addEdge(edges, edgeIds, projectId, id, 'EXPOSES', {});
      if (endpoint.handler) addEdge(edges, edgeIds, id, nodeId('Method', endpoint.handler), 'HANDLED_BY', {});
    }

    const configKeyIds = new Map();
    for (const config of systemIndex?.configKeys || []) {
      const keyId = nodeId('ConfigKey', config.key);
      configKeyIds.set(config.key, keyId);
      addNode(nodes, nodeIds, { id: keyId, type: 'ConfigKey', label: config.key, properties: { key: config.key, ownerClass: config.ownerClass, ownerField: config.ownerField } });
      addEdge(edges, edgeIds, projectId, keyId, 'DEFINES_CONFIG', {});
      const valueId = nodeId('ConfigValue', `${config.key}:${config.file}:${config.value ?? ''}`);
      addNode(nodes, nodeIds, {
        id: valueId,
        type: 'ConfigValue',
        label: `${config.key}=${config.value ?? '未知'}`,
        properties: { key: config.key, value: config.value ?? null, valueKnown: config.value != null && config.value !== '', file: config.file, source: config.source }
      });
      addEdge(edges, edgeIds, keyId, valueId, 'HAS_CONFIG_VALUE', { source: config.source, file: config.file });
      for (const accessor of config.accessorMethods || []) {
        const exactAccessor = accessor.endsWith('(*)') ? null : accessor;
        if (exactAccessor && methodIds.has(exactAccessor)) {
          addEdge(edges, edgeIds, nodeId('Method', exactAccessor), keyId, 'READS_CONFIG', { source: 'java-value-accessor' });
        }
      }
    }

    for (const method of methods) {
      const text = `${method.id || ''} ${method.sourceSnippet || ''}`.toLowerCase();
      for (const config of systemIndex?.configKeys || []) {
        const key = String(config.key || '').toLowerCase();
        if (!isSearchableConfigKey(config.key) || !text.includes(key)) continue;
        addEdge(edges, edgeIds, nodeId('Method', method.id), nodeId('ConfigKey', config.key), 'READS_CONFIG', { source: 'source-text', confidence: 0.65 });
      }
      for (const call of method.calls || []) {
        for (const config of systemIndex?.configKeys || []) {
          if ((config.accessorMethods || []).some(accessor => accessor === call.targetMethod || (accessor.endsWith('(*)') && String(call.targetMethod || '').startsWith(accessor.slice(0, -3))))) {
            addEdge(edges, edgeIds, nodeId('Method', method.id), nodeId('ConfigKey', config.key), 'READS_CONFIG', { source: 'accessor-call', line: call.line, confidence: 0.9 });
          }
        }
      }
    }

    for (const mapper of systemIndex?.mapperStatements || []) {
      const mapperId = nodeId('MapperSql', mapper.id);
      addNode(nodes, nodeIds, { id: mapperId, type: 'MapperSql', label: `${mapper.namespace}.${mapper.statementId}`, properties: mapper });
      const mapperMethod = `${mapper.namespace}#${mapper.statementId}`;
      for (const method of methods) {
        if (method.id.startsWith(mapperMethod + '(')) {
          addEdge(edges, edgeIds, nodeId('Method', method.id), mapperId, 'EXECUTES_SQL', { operation: mapper.operation });
        }
      }
      for (const table of mapper.tables || []) {
        const tableId = nodeId('Table', table);
        addNode(nodes, nodeIds, { id: tableId, type: 'Table', label: table, properties: { name: table } });
        addEdge(edges, edgeIds, mapperId, tableId, 'USES_TABLE', { operation: mapper.operation });
      }
    }

    for (const table of systemIndex?.tables || []) {
      const id = nodeId('Table', table.name);
      addNode(nodes, nodeIds, { id, type: 'Table', label: table.name, properties: table });
      addEdge(edges, edgeIds, projectId, id, 'USES_TABLE', {});
    }

    for (const api of systemIndex?.externalApis || []) {
      const id = nodeId('ExternalApi', api.target);
      addNode(nodes, nodeIds, { id, type: 'ExternalApi', label: api.target, properties: { ...api, urlKnown: api.source === 'literal-url' || api.source === 'config-url' } });
      if (api.caller) {
        addEdge(edges, edgeIds, nodeId('Method', api.caller), id, externalEdgeType(api.target, api), { source: api.source, line: api.line, confidence: api.confidence });
      } else {
        addEdge(edges, edgeIds, projectId, id, 'CALLS_EXTERNAL', { source: api.source, confidence: api.confidence });
      }
    }

    for (const dep of systemIndex?.dependencies || []) {
      const id = nodeId('Dependency', `${dep.groupId}:${dep.artifactId}`);
      addNode(nodes, nodeIds, { id, type: 'Dependency', label: `${dep.groupId}:${dep.artifactId}`, properties: dep });
      addEdge(edges, edgeIds, projectId, id, 'USES_DEPENDENCY', { version: dep.version, file: dep.file });
    }

    for (const method of methods) {
      for (const fact of inferredAsyncFacts(method)) {
        addFact(nodes, edges, nodeIds, edgeIds, fact);
      }
      for (const fact of inferredListenerFacts(method)) {
        addFact(nodes, edges, nodeIds, edgeIds, fact);
      }
    }

    for (const fact of systemIndex?.methodFacts || []) {
      addFact(nodes, edges, nodeIds, edgeIds, fact);
    }

    for (const advice of inferredAopAdvices(methods, systemIndex)) {
      addAopAdvice(nodes, edges, nodeIds, edgeIds, advice);
    }
    for (const advice of systemIndex?.aopAdvices || []) {
      addAopAdvice(nodes, edges, nodeIds, edgeIds, advice);
    }

    return {
      schemaVersion: '0.2.0',
      meta: {
        generatedAt: new Date().toISOString(),
        projectName: codeIndex?.projectName || systemIndex?.projectName || 'unknown-project',
        sourceFiles: ['code_index.json', 'system_index.json']
      },
      summary: summarize(nodes, edges),
      nodes,
      edges
    };
  }

  function addFact(nodes, edges, nodeIds, edgeIds, fact) {
    if (!fact.ownerMethod) return;
    const owner = nodeId('Method', fact.ownerMethod);
    const factType = fact.type || 'fact';
    if (factType === 'cache' && isRedisFact(fact)) {
      const redisId = nodeId('RedisOperation', `${fact.ownerMethod}:${fact.subtype}:${fact.name}:${fact.line || ''}`);
      addNode(nodes, nodeIds, { id: redisId, type: 'RedisOperation', label: fact.name || fact.subtype || 'redis', properties: fact });
      addEdge(edges, edgeIds, owner, redisId, 'USES_REDIS', { line: fact.line, confidence: fact.confidence });
    } else if (factType === 'mq') {
      const mqId = nodeId('MQTopic', fact.value || fact.name || `${fact.ownerMethod}:${fact.line || ''}`);
      addNode(nodes, nodeIds, { id: mqId, type: 'MQTopic', label: fact.value || fact.name || 'unknown-mq-topic', properties: fact });
      addEdge(edges, edgeIds, owner, mqId, fact.subtype === 'consume' ? 'CONSUMES_MQ' : 'PUBLISHES_MQ', { line: fact.line, confidence: fact.confidence });
      if (fact.subtype === 'consume') {
        addEdge(edges, edgeIds, mqId, owner, 'CONSUMES_MQ', { line: fact.line, confidence: fact.confidence });
      }
    } else if (factType === 'async') {
      const threadId = nodeId('ThreadPool', fact.name || `${fact.ownerMethod}:${fact.line || ''}`);
      addNode(nodes, nodeIds, { id: threadId, type: 'ThreadPool', label: fact.name || 'async-executor', properties: fact });
      addEdge(edges, edgeIds, owner, threadId, fact.subtype === 'annotation' ? 'ASYNC_METHOD' : 'SUBMITS_ASYNC', { line: fact.line, confidence: fact.confidence });
    } else if (factType === 'scheduled-job') {
      const scheduledId = nodeId('ScheduledJob', fact.ownerMethod);
      addNode(nodes, nodeIds, { id: scheduledId, type: 'ScheduledJob', label: fact.ownerMethod, properties: fact });
      addEdge(edges, edgeIds, scheduledId, owner, 'SCHEDULED_ENTRY', { line: fact.line, confidence: fact.confidence });
    } else {
      const factId = nodeId('MethodFact', fact.id || `${fact.ownerMethod}:${fact.type}:${fact.line || ''}`);
      addNode(nodes, nodeIds, { id: factId, type: 'MethodFact', label: fact.name || fact.type, properties: fact });
      addEdge(edges, edgeIds, owner, factId, 'HAS_FACT', { type: fact.type, line: fact.line, confidence: fact.confidence });
    }
  }

  function addAopAdvice(nodes, edges, nodeIds, edgeIds, advice) {
    const id = nodeId('AopAdvice', advice.id || `${advice.aspectClass}:${advice.adviceType}:${advice.targetMethod || advice.pointcut}`);
    addNode(nodes, nodeIds, { id, type: 'AopAdvice', label: advice.aspectClass || advice.pointcut || 'AOP advice', properties: advice });
    if (advice.targetMethod) {
      addEdge(edges, edgeIds, nodeId('Method', advice.targetMethod), id, 'ENHANCED_BY_AOP', { adviceType: advice.adviceType, confidence: advice.confidence, source: advice.source });
    }
  }

  function inferredAopAdvices(methods, systemIndex) {
    const result = [];
    const hasHystrixAspect = JSON.stringify(systemIndex || {}).includes('HystrixCommandAspect');
    for (const method of methods) {
      const text = method.sourceSnippet || '';
      if (text.includes('@HystrixCommand') || (hasHystrixAspect && text.includes('HystrixCommand'))) {
        result.push({
          id: `hystrix:${method.id}`,
          adviceType: 'around',
          aspectClass: 'com.netflix.hystrix.contrib.javanica.aop.aspectj.HystrixCommandAspect',
          targetMethod: method.id,
          source: 'annotation',
          evidence: '@HystrixCommand',
          file: method.file,
          line: method.startLine,
          confidence: 0.8,
          reason: 'method annotation is handled by Hystrix AOP aspect'
        });
      }
      if (text.includes('@TspMethod')) {
        result.push({
          id: `tsp:${method.id}`,
          adviceType: 'around',
          aspectClass: 'TSP/AOP framework',
          targetMethod: method.id,
          source: 'annotation',
          evidence: '@TspMethod',
          file: method.file,
          line: method.startLine,
          confidence: 0.7,
          reason: 'TSP method annotation indicates framework/AOP-mediated external call'
        });
      }
    }
    return result;
  }

  function inferredAsyncFacts(method) {
    const facts = [];
    const annotations = method.annotations || [];
    if (annotations.some(annotation => String(annotation).endsWith('.Async') || String(annotation) === 'Async')) {
      facts.push({
        id: `${method.id}:async:annotation`,
        type: 'async',
        subtype: 'annotation',
        name: 'Spring @Async',
        ownerMethod: method.id,
        file: method.file,
        line: method.startLine,
        confidence: 0.85,
        source: 'annotation',
        reason: 'method is annotated as async'
      });
    }
    if (annotations.some(annotation => String(annotation).endsWith('.Scheduled') || String(annotation) === 'Scheduled')) {
      facts.push({
        id: `${method.id}:scheduled`,
        type: 'scheduled-job',
        subtype: 'scheduled',
        name: '@Scheduled',
        ownerMethod: method.id,
        file: method.file,
        line: method.startLine,
        confidence: 0.9,
        source: 'annotation',
        reason: 'scheduled method entry'
      });
    }
    for (const call of method.calls || []) {
      if (!isAsyncCall(call)) continue;
      facts.push({
        id: `${method.id}:async:${call.methodName}:${call.line || ''}`,
        type: 'async',
        subtype: 'submit',
        name: `${call.qualifier ? `${call.qualifier}.` : ''}${call.methodName}`,
        ownerMethod: method.id,
        file: method.file,
        line: call.line,
        confidence: 0.65,
        source: 'method-call',
        reason: 'standard async API call'
      });
    }
    return facts;
  }

  function inferredListenerFacts(method) {
    const facts = [];
    for (const annotation of method.annotations || []) {
      const name = String(annotation).split('.').pop();
      if (!/Listener|Kafka|Rabbit|RocketMQ|StreamListener|JmsListener/.test(name)) continue;
      facts.push({
        id: `${method.id}:mq:consume:${name}`,
        type: 'mq',
        subtype: 'consume',
        name,
        value: null,
        ownerMethod: method.id,
        file: method.file,
        line: method.startLine,
        confidence: 0.75,
        source: 'annotation',
        reason: 'message listener annotation'
      });
    }
    return facts;
  }

  function isAsyncCall(call) {
    const methodName = call?.methodName || '';
    const text = JSON.stringify(call || {}).toLowerCase();
    return methodName === 'submit' || methodName === 'execute' || methodName === 'runAsync'
      || methodName === 'supplyAsync' || methodName === 'sendAsync' || methodName.startsWith('schedule')
      || (methodName === 'start' && text.includes('thread'));
  }

  function flattenMethods(codeIndex) {
    const result = [];
    for (const file of codeIndex?.files || []) {
      for (const klass of file.classes || []) {
        walkClass(klass, file, (classNode, method) => {
          if (!method) return;
          result.push({
            ...method,
            classId: classNode.id,
            className: classNode.qualifiedName || classNode.id || classNode.name,
            file: method.file || file.path,
            imports: file.imports || []
          });
        });
      }
    }
    return result;
  }

  function walkClass(klass, file, visit) {
    visit(klass, null);
    for (const method of klass.methods || []) visit(klass, method);
    for (const inner of klass.innerClasses || []) walkClass(inner, file, visit);
  }

  function isExternalCodeCall(call, methodIds, options) {
    if (!call.targetMethod || methodIds.has(call.targetMethod)) return false;
    const target = String(call.targetMethod);
    if (target.startsWith('java.') || target.startsWith('javax.') || target.startsWith('jakarta.')
      || target.startsWith('org.slf4j.') || target.startsWith('org.apache.commons.')
      || target.startsWith('com.alibaba.fastjson.') || target.startsWith('lombok.')) return false;
    const text = `${target} ${call.qualifier || ''} ${call.methodName || ''}`.toLowerCase();
    return text.includes('service') || text.includes('client') || text.includes('iface') || text.includes('api')
      || text.includes('rpc') || text.includes('idl') || text.includes('thrift') || text.includes('dubbo')
      || options.includeAllExternalCalls === true;
  }

  function inferAsyncDispatchTarget(call, methods) {
    if (!call || call.methodName !== 'offer' || !call.qualifier) return null;
    const qualifier = String(call.qualifier);
    if (!/handler|queue|executor/i.test(qualifier)) return null;
    const simpleClass = qualifier.charAt(0).toUpperCase() + qualifier.slice(1);
    const candidates = [];
    for (const method of methods || []) {
      const className = String(method.id || '').split('#')[0].split('.').pop();
      if (className === simpleClass && /#execute\(/.test(method.id || '')) candidates.push(method.id);
    }
    return candidates.length === 1 ? candidates[0] : null;
  }

  function externalSourceForCall(target, call) {
    const text = `${target} ${call.qualifier || ''}`.toLowerCase();
    if (text.includes('idl') || text.includes('iface') || text.includes('thrift')) return 'external-idl-api';
    if (text.includes('dubbo') || text.includes('rpc')) return 'external-rpc-api';
    return 'external-jar-api';
  }

  function externalEdgeType(target, call) {
    const source = externalSourceForCall(target, call);
    if (source === 'external-idl-api') return 'CALLS_EXTERNAL_IDL';
    if (source === 'external-rpc-api') return 'CALLS_EXTERNAL_RPC';
    return 'CALLS_EXTERNAL';
  }

  function isRedisFact(fact) {
    const text = JSON.stringify(fact || {}).toLowerCase();
    return text.includes('redis') || text.includes('jedis') || text.includes('hgetall') || text.includes('setex') || text.includes('pexpire') || text.includes('hincrby');
  }

  function isSearchableConfigKey(key) {
    const value = String(key || '').trim();
    if (value.length < 4 || value.length > 120) return false;
    const lower = value.toLowerCase();
    if (['id', 'class', 'name', 'value', 'type', 'ref', 'key', 'http', 'version', 'p'].includes(lower)) return false;
    return value.includes('.') || value.includes('-') || value.includes('_') || value.includes('[');
  }

  function addNode(nodes, nodeIds, node) {
    if (!node.id || nodeIds.has(node.id)) return;
    nodeIds.add(node.id);
    nodes.push(node);
  }

  function addEdge(edges, edgeIds, from, to, type, properties = {}) {
    if (!from || !to) return;
    const id = `${from}--${type}--${to}--${properties.line || ''}--${properties.source || ''}`;
    if (edgeIds.has(id)) return;
    edgeIds.add(id);
    edges.push({ id, from, to, type, properties });
  }

  function nodeId(type, value) {
    return `${type}:${String(value || 'unknown').replace(/\s+/g, ' ').trim()}`;
  }

  function summarize(nodes, edges) {
    const nodesByType = {};
    const edgesByType = {};
    for (const node of nodes) nodesByType[node.type] = (nodesByType[node.type] || 0) + 1;
    for (const edge of edges) edgesByType[edge.type] = (edgesByType[edge.type] || 0) + 1;
    return { nodes: nodes.length, edges: edges.length, nodesByType, edgesByType };
  }

  return { buildKnowledgeGraph, flattenMethods };
});
