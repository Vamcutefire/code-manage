(function (root, factory) {
  if (typeof module === 'object' && module.exports) {
    module.exports = factory();
  } else {
    root.SystemIndexAnalyzer = factory();
  }
})(typeof globalThis !== 'undefined' ? globalThis : this, function () {
  function analyzeImpact(codeIndex, systemIndex, query, options = {}) {
    const normalizedQuery = String(query || '').trim().toLowerCase();
    const endpointQuery = hasEndpointMatch(systemIndex, normalizedQuery);
    const upstreamDepth = options.upstreamDepth ?? (endpointQuery ? 2 : Number.POSITIVE_INFINITY);
    const methods = flattenMethods(codeIndex);
    const methodById = new Map(methods.map(method => [method.id, method]));
    const callers = buildCallers(methods, methodById);
    const seedMethods = findSeedMethods(methods, systemIndex, normalizedQuery);
    const methodSet = expandMethods(seedMethods, methodById, callers, upstreamDepth);
    const relatedMethods = [...methodSet].map(id => methodById.get(id)).filter(Boolean);
    const methodIds = new Set(relatedMethods.map(method => method.id));
    const files = uniqueBy(relatedMethods.map(method => method.file).filter(Boolean).map(path => ({ path })), 'path');
    const endpoints = relatedEndpoints(systemIndex, methodIds, normalizedQuery);
    const externalApis = uniqueBy([
      ...relatedExternalApis(systemIndex, methodIds, normalizedQuery),
      ...inferredExternalApis(relatedMethods, methodById)
    ], 'id');
    const mapperStatements = relatedMappers(systemIndex, methodIds, normalizedQuery);
    const tables = relatedTables(systemIndex, mapperStatements, normalizedQuery);
    const configKeys = relatedConfigKeys(systemIndex, relatedMethods, externalApis, normalizedQuery);
    const dependencies = relatedDependencies(codeIndex, systemIndex, relatedMethods, normalizedQuery);
    const methodFacts = uniqueBy([
      ...relatedMethodFacts(systemIndex, methodIds, normalizedQuery),
      ...inferredAsyncFacts(relatedMethods),
      ...inferredListenerFacts(relatedMethods)
    ], fact => fact.id || `${fact.ownerMethod}:${fact.type}:${fact.subtype}:${fact.name}:${fact.source}:${fact.line || ''}`);
    const aopAdvices = uniqueBy([
      ...relatedAopAdvices(systemIndex, methodIds, normalizedQuery),
      ...inferredAopAdvices(relatedMethods, systemIndex)
    ], advice => advice.id || `${advice.aspectClass}:${advice.adviceType}:${advice.targetMethod}:${advice.pointcut}`);
    const hierarchy = buildHierarchy(codeIndex, systemIndex, relatedMethods, {
      seedMethods,
      endpoints,
      externalApis,
      configKeys,
      mapperStatements,
      tables,
      dependencies,
      methodFacts,
      aopAdvices
    });

    return {
      query,
      seedMethods,
      methods: relatedMethods,
      files,
      endpoints,
      externalApis,
      configKeys,
      mapperStatements,
      tables,
      dependencies,
      methodFacts,
      aopAdvices,
      hierarchy,
      stats: {
        seedMethods: seedMethods.length,
        methods: relatedMethods.length,
        files: files.length,
        endpoints: endpoints.length,
        externalApis: externalApis.length,
        configKeys: configKeys.length,
        mapperStatements: mapperStatements.length,
        tables: tables.length,
        dependencies: dependencies.length,
        methodFacts: methodFacts.length,
        aopAdvices: aopAdvices.length
      }
    };
  }

  function buildHierarchy(codeIndex, systemIndex, methods, related, options = {}) {
    const methodsById = new Map(methods.map(method => [method.id, method]));
    const classes = new Map();
    for (const method of methods) {
      const className = method.className || method.classId || (method.id || '').split('#')[0] || 'unknown-class';
      if (!classes.has(className)) {
        classes.set(className, {
          name: className,
          file: method.file,
          configKeys: [],
          databases: systemIndex?.databases || [],
          dataResources: [],
          tables: [],
          externalApis: [],
          dependencies: [],
          aopAdvices: [],
          downstream: [],
          unknowns: [],
          methods: []
        });
      }
      classes.get(className).methods.push(buildMethodNode(method, related, methodsById));
    }

    for (const classNode of classes.values()) {
      classNode.configKeys = uniqueBy(classNode.methods.flatMap(method => method.configKeys), item => `${item.file}:${item.key}`);
      classNode.dataResources = mergeDataResources(classNode.methods.flatMap(method => method.dataResources || []));
      classNode.tables = uniqueBy(classNode.methods.flatMap(method => method.tables), 'name');
      classNode.externalApis = uniqueBy(classNode.methods.flatMap(method => method.externalApis), 'id');
      classNode.dependencies = uniqueBy(classNode.methods.flatMap(method => method.dependencies), item => `${item.groupId}:${item.artifactId}`);
      classNode.aopAdvices = uniqueBy(classNode.methods.flatMap(method => method.aopAdvices || []), 'id');
      classNode.downstream = uniqueBy(classNode.methods.flatMap(method => method.downstream), item => `${item.from}->${item.to}`);
      classNode.unknowns = classUnknowns(classNode);
    }

    const project = {
      name: codeIndex?.projectName || systemIndex?.projectName || 'unknown-project',
      version: systemIndex?.source?.projectVersion || null,
      branch: systemIndex?.source?.gitBranch || null,
      commit: systemIndex?.source?.gitShortCommit || systemIndex?.source?.gitCommit || null,
      configKeys: related.configKeys,
      databases: systemIndex?.databases || [],
      dataResources: dataResourcesFor({ configKeys: related.configKeys, tables: related.tables, methodFacts: related.methodFacts }),
      tables: related.tables,
      externalApis: related.externalApis,
      dependencies: related.dependencies,
      aopAdvices: related.aopAdvices,
      downstream: uniqueBy([...classes.values()].flatMap(klass => klass.downstream), item => `${item.from}->${item.to}`),
      unknowns: projectUnknowns(related),
      interfaces: buildInterfaceFlows(related, methodsById),
      classes: [...classes.values()].sort((a, b) => a.name.localeCompare(b.name))
    };
    return { project };
  }

  function buildInterfaceFlows(related, methodsById) {
    const methodIds = new Set(methodsById.keys());
    const endpoints = related.endpoints.length
      ? related.endpoints
      : [{
          id: 'unknown-entry',
          method: 'UNKNOWN',
          path: '项目内未找到入口接口',
          handler: related.seedMethods[0]?.id || null,
          file: related.seedMethods[0]?.file || null,
          unknown: true
        }];

    return endpoints.map(endpoint => {
      const root = methodsById.get(endpoint.handler) || related.seedMethods[0] || null;
      const orderedMethods = root ? collectOrderedMethods(root.id, methodsById, methodIds, new Set()) : [];
      const classes = groupOrderedMethodsByClass(orderedMethods.map(method => buildMethodNode(method, related, methodsById)));
      return {
        id: endpoint.id || `${endpoint.method || ''} ${endpoint.path || ''}`,
        method: endpoint.method,
        path: endpoint.path,
        handler: endpoint.handler,
        file: endpoint.file,
        configKeys: uniqueBy(classes.flatMap(klass => klass.configKeys), item => `${item.file}:${item.key}`),
        dataResources: mergeDataResources(classes.flatMap(klass => klass.dataResources || [])),
        tables: uniqueBy(classes.flatMap(klass => klass.tables), 'name'),
        externalApis: uniqueBy(classes.flatMap(klass => klass.externalApis), 'id'),
        dependencies: uniqueBy(classes.flatMap(klass => klass.dependencies), item => `${item.groupId}:${item.artifactId}`),
        aopAdvices: uniqueBy(classes.flatMap(klass => klass.aopAdvices || []), 'id'),
        unknowns: endpoint.unknown ? ['entry interface not found in project index'] : [],
        classes
      };
    });
  }

  function collectOrderedMethods(methodId, methodsById, allowedIds, visited) {
    if (!methodId || visited.has(methodId) || !methodsById.has(methodId) || !allowedIds.has(methodId)) {
      return [];
    }
    visited.add(methodId);
    const method = methodsById.get(methodId);
    const result = [method];
    for (const call of method.calls || []) {
      if (call.targetMethod && methodsById.has(call.targetMethod) && allowedIds.has(call.targetMethod)) {
        result.push(...collectOrderedMethods(call.targetMethod, methodsById, allowedIds, visited));
        continue;
      }
      const asyncTarget = inferAsyncDispatchTarget(call, methodsById);
      if (asyncTarget && allowedIds.has(asyncTarget)) {
        result.push(...collectOrderedMethods(asyncTarget, methodsById, allowedIds, visited));
      }
    }
    return result;
  }

  function groupOrderedMethodsByClass(methodNodes) {
    const classes = [];
    const byName = new Map();
    for (const method of methodNodes) {
      const className = (method.id || '').split('#')[0] || 'unknown-class';
      if (!byName.has(className)) {
        const classNode = {
          name: className,
          file: method.file,
          configKeys: [],
          dataResources: [],
          tables: [],
          externalApis: [],
          dependencies: [],
          aopAdvices: [],
          downstream: [],
          unknowns: [],
          methods: []
        };
        byName.set(className, classNode);
        classes.push(classNode);
      }
      byName.get(className).methods.push(method);
    }
    for (const classNode of classes) {
      classNode.configKeys = uniqueBy(classNode.methods.flatMap(method => method.configKeys), item => `${item.file}:${item.key}`);
      classNode.dataResources = mergeDataResources(classNode.methods.flatMap(method => method.dataResources || []));
      classNode.tables = uniqueBy(classNode.methods.flatMap(method => method.tables), 'name');
      classNode.externalApis = uniqueBy(classNode.methods.flatMap(method => method.externalApis), 'id');
      classNode.dependencies = uniqueBy(classNode.methods.flatMap(method => method.dependencies), item => `${item.groupId}:${item.artifactId}`);
      classNode.aopAdvices = uniqueBy(classNode.methods.flatMap(method => method.aopAdvices || []), 'id');
      classNode.downstream = uniqueBy(classNode.methods.flatMap(method => method.downstream), item => `${item.from}->${item.to}`);
      classNode.unknowns = classUnknowns(classNode);
    }
    return classes;
  }

  function buildMethodNode(method, related, methodsById) {
    const methodText = `${method.id || ''} ${method.sourceSnippet || ''}`.toLowerCase();
    const mapperStatements = related.mapperStatements.filter(mapper => mapperMatchesMethod(mapper, method));
    const mapperTables = new Set(mapperStatements.flatMap(mapper => mapper.tables || []));
    const tables = related.tables.filter(table => mapperTables.has(table.name) || contains(methodText, String(table.name || '').toLowerCase()));
    const externalApis = related.externalApis.filter(api => api.caller === method.id || contains(methodText, String(api.target || '').toLowerCase()));
    const directConfigKeys = related.configKeys.filter(config => {
      const key = String(config.key || '').toLowerCase();
      return (isSearchableConfigKey(config.key) && (methodText.includes(key) || externalApis.some(api => contains(JSON.stringify(api), key))))
        || configMatchesMethod(config, method);
    });
    const directConfigKeyNames = new Set(directConfigKeys.map(config => String(config.key || '').toLowerCase()).filter(Boolean));
    const configKeys = uniqueBy([
      ...directConfigKeys,
      ...related.configKeys.filter(config => directConfigKeyNames.has(String(config.key || '').toLowerCase()))
    ], item => `${item.file}:${item.key}`);
    const dependencies = related.dependencies.filter(dep => {
      const imports = (method.imports || []).join('\n').toLowerCase();
      const group = String(dep.groupId || '').toLowerCase();
      const artifact = String(dep.artifactId || '').toLowerCase().replace(/-/g, '.');
      return (group && imports.includes(group)) || (artifact && imports.includes(artifact));
    });
    const methodFacts = (related.methodFacts || []).filter(fact =>
      fact.ownerMethod === method.id || (!fact.ownerMethod && contains(`${methodText} ${method.id}`, String(fact.name || '').toLowerCase()))
    );
    const aopAdvices = (related.aopAdvices || []).filter(advice => advice.targetMethod === method.id || advice.ownerMethod === method.id);
    const downstream = (method.calls || []).map(call => {
      const asyncTarget = inferAsyncDispatchTarget(call, methodsById);
      return {
        from: method.id,
        to: asyncTarget || call.targetMethod || call.methodName || 'unknown-target',
        methodName: call.methodName,
        line: call.line,
        resolved: Boolean(asyncTarget || call.targetMethod),
        inProject: Boolean(asyncTarget || (call.targetMethod && methodsById.has(call.targetMethod))),
        relation: asyncTarget ? 'ASYNC_DISPATCH' : 'CALLS'
      };
    });
    const valueRefs = buildValueRefs(method, { configKeys, tables, externalApis, mapperStatements, downstream, methodFacts, aopAdvices });
    return {
      id: method.id,
      name: method.name,
      signature: method.signature,
      file: method.file,
      startLine: method.startLine,
      endLine: method.endLine,
      configKeys,
      dataResources: dataResourcesFor({ configKeys, tables, methodFacts }),
      databases: [],
      tables,
      externalApis,
      dependencies,
      methodFacts,
      aopAdvices,
      mapperStatements,
      downstream,
      valueRefs,
      unknowns: methodUnknowns({ configKeys, tables, externalApis, dependencies, mapperStatements, downstream })
    };
  }

  function buildValueRefs(method, related) {
    const refs = [];
    for (const config of related.configKeys || []) {
      refs.push({
        type: 'config',
        name: config.key,
        value: config.value ?? null,
        valueKnown: config.value != null && config.value !== '',
        source: config.source || 'config',
        evidence: config.file || method.file,
        ownerMethod: method.id,
        confidence: config.source === 'java-value-annotation' ? 0.9 : 0.75,
        reason: config.source === 'java-value-annotation' ? 'matched @Value accessor or key usage' : 'matched config key/value usage'
      });
    }
    for (const input of inputRefs(method)) refs.push(input);
    for (const table of related.tables || []) {
      refs.push({
        type: 'data-source',
        subtype: 'mysql',
        name: table.name,
        value: table.name,
        valueKnown: true,
        source: 'mapper-or-sql',
        evidence: (table.sources || []).join(', '),
        ownerMethod: method.id,
        confidence: 0.85,
        reason: 'table matched mapper/sql relation'
      });
    }
    for (const api of related.externalApis || []) {
      refs.push({
        type: 'external-api',
        name: api.target,
        value: api.source === 'literal-url' || api.source === 'config-url' ? api.target : null,
        valueKnown: api.source === 'literal-url' || api.source === 'config-url',
        source: api.source || 'external-api',
        evidence: `${api.file || method.file}:${api.line || ''}`,
        ownerMethod: method.id,
        confidence: api.confidence ?? 0.6,
        reason: api.fallbackReason || 'external call matched current method'
      });
    }
    for (const fact of related.methodFacts || []) {
      refs.push({
        type: fact.type || 'unknown',
        subtype: fact.subtype,
        name: fact.name || fact.subtype || fact.type,
        value: fact.value ?? null,
        valueKnown: Boolean(fact.valueKnown),
        source: fact.source || 'method-fact',
        evidence: fact.evidence || `${fact.file || method.file || ''}:${fact.line || ''}`,
        ownerMethod: method.id,
        confidence: fact.confidence ?? 0.5,
        reason: fact.reason || `${fact.type || 'fact'} detected in method`
      });
    }
    for (const advice of related.aopAdvices || []) {
      refs.push({
        type: 'aop',
        subtype: advice.adviceType,
        name: advice.aspectClass || advice.pointcut || 'aop-advice',
        value: advice.targetMethod || null,
        valueKnown: Boolean(advice.targetMethod),
        source: advice.source || 'aop',
        evidence: advice.evidence || `${advice.file || method.file || ''}:${advice.line || ''}`,
        ownerMethod: method.id,
        confidence: advice.confidence ?? 0.5,
        reason: advice.reason || 'AOP advice matched current method'
      });
    }
    for (const call of related.downstream || []) {
      if (!call.resolved) {
        refs.push({
          type: 'unknown',
          name: call.methodName || call.to,
          value: null,
          valueKnown: false,
          source: 'unresolved-call',
          evidence: `${method.file || ''}:${call.line || ''}`,
          ownerMethod: method.id,
          confidence: 0.35,
          reason: 'PSI did not resolve this downstream call to a project method'
        });
      }
    }
    if (!refs.some(ref => ref.type === 'unknown')) {
      refs.push({
        type: 'unknown',
        name: 'unresolved-runtime-values',
        value: null,
        valueKnown: false,
        source: 'runtime',
        evidence: method.id,
        ownerMethod: method.id,
        confidence: 0.2,
        reason: 'runtime values may depend on request, environment, or external systems not fully represented in project index'
      });
    }
    return uniqueBy(refs, ref => `${ref.type}:${ref.name}:${ref.source}:${ref.evidence}`);
  }

  function inputRefs(method) {
    const refs = [];
    const snippet = method.sourceSnippet || '';
    for (const parameter of method.parameters || []) {
      const name = parameter.name;
      if (!name) continue;
      refs.push({
        type: 'input',
        name,
        value: null,
        valueKnown: false,
        source: 'method-parameter',
        evidence: `${parameter.type || 'unknown'} ${name}`,
        ownerMethod: method.id,
        confidence: 0.8,
        reason: `value comes from method parameter ${name}`
      });
      const getter = new RegExp(`${escapeRegExp(name)}\\.get([A-Z][A-Za-z0-9_]*)\\s*\\(`, 'g');
      let match;
      while ((match = getter.exec(snippet))) {
        const field = match[1].charAt(0).toLowerCase() + match[1].slice(1);
        refs.push({
          type: 'input',
          name: `${name}.${field}`,
          value: null,
          valueKnown: false,
          source: 'method-parameter',
          evidence: `${name}.get${match[1]}()`,
          ownerMethod: method.id,
          confidence: 0.85,
          reason: `value comes from method parameter ${name}`
        });
      }
      const booleanGetter = new RegExp(`${escapeRegExp(name)}\\.is([A-Z][A-Za-z0-9_]*)\\s*\\(`, 'g');
      while ((match = booleanGetter.exec(snippet))) {
        const field = match[1].charAt(0).toLowerCase() + match[1].slice(1);
        refs.push({
          type: 'input',
          name: `${name}.${field}`,
          value: null,
          valueKnown: false,
          source: 'method-parameter',
          evidence: `${name}.is${match[1]}()`,
          ownerMethod: method.id,
          confidence: 0.85,
          reason: `value comes from method parameter ${name}`
        });
      }
    }
    return refs;
  }

  function escapeRegExp(value) {
    return String(value).replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  }

  function dataResourcesFor(node) {
    const resources = [];
    for (const table of node.tables || []) {
      resources.push({ type: 'mysql-table', name: table.name, value: table.name, source: (table.sources || []).join(', ') });
    }
    for (const config of node.configKeys || []) {
      const text = `${config.key || ''} ${config.value || ''}`.toLowerCase();
      if (text.includes('redis')) {
        resources.push({ type: 'redis-config', name: config.key, value: config.value, source: config.file });
      } else if (text.includes('jdbc') || text.includes('mysql') || text.includes('datasource') || text.includes('database')) {
        resources.push({ type: 'database-config', name: config.key, value: config.value, source: config.file });
      } else if (text.includes('mongo')) {
        resources.push({ type: 'mongo-config', name: config.key, value: config.value, source: config.file });
      }
    }
    for (const fact of node.methodFacts || []) {
      const evidence = fact.evidence || `${fact.file || ''}${fact.line ? `:${fact.line}` : ''}`;
      if (isRedisFact(fact)) {
        resources.push({
          type: 'redis-operation',
          name: fact.name || fact.subtype || 'redis',
          value: fact.value ?? null,
          source: evidence,
          ownerMethod: fact.ownerMethod,
          valueKnown: Boolean(fact.valueKnown),
          reason: fact.reason || 'Redis/Jedis usage detected in method'
        });
      } else if (isCacheFact(fact)) {
        resources.push({
          type: 'cache-operation',
          name: fact.name || fact.subtype || 'cache',
          value: fact.value ?? null,
          source: evidence,
          ownerMethod: fact.ownerMethod,
          valueKnown: Boolean(fact.valueKnown),
          reason: fact.reason || 'cache usage detected in method'
        });
      }
    }
    return mergeDataResources(resources);
  }

  function isRedisFact(fact) {
    const text = JSON.stringify(fact || {}).toLowerCase();
    return text.includes('redis')
      || text.includes('jedis')
      || text.includes('redisson')
      || text.includes('hgetall')
      || text.includes('setex')
      || text.includes('pexpire')
      || text.includes('hincrby');
  }

  function isCacheFact(fact) {
    const text = JSON.stringify(fact || {}).toLowerCase();
    return fact?.type === 'cache' || text.includes('@cache') || text.includes('ehcache');
  }

  function mergeDataResources(resources) {
    return uniqueBy(resources || [], item => `${item.type}:${item.name}:${item.value}:${item.ownerMethod || item.source || ''}`);
  }

  function methodUnknowns(node) {
    const unknowns = [];
    if (!node.configKeys.length) unknowns.push('config not directly found for method');
    if (!node.tables.length) unknowns.push('database not directly found for method');
    if (!node.externalApis.length) unknowns.push('external api not directly found for method');
    if (!node.dependencies.length) unknowns.push('dependency not directly inferred for method');
    if (node.downstream.some(ref => !ref.resolved)) unknowns.push('some downstream calls are unresolved by PSI');
    return unknowns;
  }

  function classUnknowns(classNode) {
    const unknowns = [];
    if (!classNode.configKeys.length) unknowns.push('config not found for class scope');
    if (!classNode.tables.length) unknowns.push('database/table not found for class scope');
    if (!classNode.externalApis.length) unknowns.push('external api not found for class scope');
    return unknowns;
  }

  function projectUnknowns(related) {
    const unknowns = [];
    if (!related.configKeys.length) unknowns.push('no related config keys found in project index');
    if (!related.tables.length) unknowns.push('no related database tables found in project index');
    if (!related.externalApis.length) unknowns.push('no related external apis found in project index');
    if (!related.dependencies.length) unknowns.push('no related dependencies inferred from imports');
    return unknowns;
  }

  function flattenMethods(codeIndex) {
    const result = [];
    for (const file of codeIndex?.files || []) {
      for (const klass of file.classes || []) {
        walkClass(klass, file, result);
      }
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
    for (const inner of klass.innerClasses || []) {
      walkClass(inner, file, result);
    }
  }

  function buildCallers(methods, methodById) {
    const callers = new Map();
    for (const method of methods) {
      for (const call of method.calls || []) {
        const targets = [];
        if (call.targetMethod && methodById.has(call.targetMethod)) {
          targets.push(call.targetMethod);
        }
        const asyncTarget = inferAsyncDispatchTarget(call, methodById);
        if (asyncTarget) {
          targets.push(asyncTarget);
        }
        for (const target of targets) {
          if (!callers.has(target)) callers.set(target, new Set());
          callers.get(target).add(method.id);
        }
      }
    }
    return callers;
  }

  function hasEndpointMatch(systemIndex, query) {
    return Boolean(query) && (systemIndex?.endpoints || []).some(endpoint => contains(JSON.stringify(endpoint), query));
  }

  function findSeedMethods(methods, systemIndex, query) {
    if (!query) return [];
    const seeds = new Map();
    const endpointMatches = (systemIndex?.endpoints || []).filter(endpoint => contains(JSON.stringify(endpoint), query));
    if (endpointMatches.length) {
      for (const endpoint of endpointMatches) {
        const method = methods.find(item => item.id === endpoint.handler);
        if (method) seeds.set(method.id, method);
      }
      return [...seeds.values()];
    }
    for (const method of methods) {
      if (matches(method, query, ['id', 'name', 'signature', 'file', 'sourceSnippet', 'className'])) {
        seeds.set(method.id, method);
      }
    }
    for (const api of systemIndex?.externalApis || []) {
      if (contains(JSON.stringify(api), query)) {
        const method = methods.find(item => item.id === api.caller);
        if (method) seeds.set(method.id, method);
      }
    }
    for (const mapper of systemIndex?.mapperStatements || []) {
      if (!contains(JSON.stringify(mapper), query)) continue;
      for (const method of methods) {
        if (mapperMatchesMethod(mapper, method)) seeds.set(method.id, method);
      }
    }
    return [...seeds.values()];
  }

  function expandMethods(seedMethods, methodById, callers, upstreamDepth) {
    const result = new Set(seedMethods.map(method => method.id));
    const visitDownstream = (id, visiting = new Set()) => {
      if (visiting.has(id)) return;
      visiting.add(id);
      const method = methodById.get(id);
      for (const call of method?.calls || []) {
        const target = call.targetMethod && methodById.has(call.targetMethod)
          ? call.targetMethod
          : inferAsyncDispatchTarget(call, methodById);
        if (!target) continue;
        result.add(target);
        visitDownstream(target, visiting);
      }
      visiting.delete(id);
    };
    const visitedUpstream = new Set();
    const visitUpstream = (id, depth) => {
      if (depth <= 0) return;
      const key = `${id}:${depth}`;
      if (visitedUpstream.has(key)) return;
      visitedUpstream.add(key);
      for (const caller of callers.get(id) || []) {
        result.add(caller);
        visitUpstream(caller, depth - 1);
      }
    };
    for (const method of seedMethods) {
      visitDownstream(method.id);
      visitUpstream(method.id, upstreamDepth);
    }
    return result;
  }

  function relatedEndpoints(systemIndex, methodIds, query) {
    return uniqueBy((systemIndex?.endpoints || []).filter(endpoint =>
      methodIds.has(endpoint.handler) || contains(JSON.stringify(endpoint), query)
    ), 'id');
  }

  function relatedExternalApis(systemIndex, methodIds, query) {
    return uniqueBy((systemIndex?.externalApis || []).filter(api =>
      methodIds.has(api.caller) || contains(JSON.stringify(api), query)
    ), 'id');
  }

  function inferredExternalApis(methods, methodById) {
    const result = [];
    for (const method of methods || []) {
      for (const call of method.calls || []) {
        if (!isExternalCodeCall(call, methodById)) continue;
        const target = call.targetMethod || call.methodName || 'unknown-external-call';
        result.push({
          id: `${method.id} -> ${target} @ ${call.line || ''}`,
          target,
          source: externalSourceForCall(target, call),
          caller: method.id,
          file: method.file,
          line: call.line,
          callMethod: target,
          confidence: call.confidence ?? 0.7,
          fallbackReason: 'url-unresolved-external-jar'
        });
      }
    }
    return result;
  }

  function inferAsyncDispatchTarget(call, methodById) {
    if (!call || call.methodName !== 'offer' || !call.qualifier) return null;
    const qualifier = String(call.qualifier);
    if (!/handler|queue|executor/i.test(qualifier)) return null;
    const simpleClass = qualifier.charAt(0).toUpperCase() + qualifier.slice(1);
    const candidates = [];
    for (const id of methodById.keys()) {
      const className = id.split('#')[0].split('.').pop();
      if (className === simpleClass && /#execute\(/.test(id)) candidates.push(id);
    }
    return candidates.length === 1 ? candidates[0] : null;
  }

  function isExternalCodeCall(call, methodById) {
    if (!call.targetMethod || methodById.has(call.targetMethod)) return false;
    const target = String(call.targetMethod);
    if (target.startsWith('java.') || target.startsWith('javax.') || target.startsWith('jakarta.')
      || target.startsWith('org.slf4j.') || target.startsWith('org.apache.commons.')
      || target.startsWith('com.alibaba.fastjson.') || target.startsWith('lombok.')) return false;
    const text = `${target} ${call.qualifier || ''} ${call.methodName || ''}`.toLowerCase();
    return text.includes('service') || text.includes('client') || text.includes('iface') || text.includes('api')
      || text.includes('rpc') || text.includes('idl') || text.includes('thrift') || text.includes('dubbo');
  }

  function externalSourceForCall(target, call) {
    const text = `${target} ${call?.qualifier || ''}`.toLowerCase();
    if (text.includes('idl') || text.includes('iface') || text.includes('thrift')) return 'external-idl-api';
    if (text.includes('dubbo') || text.includes('rpc')) return 'external-rpc-api';
    return 'external-jar-api';
  }

  function relatedMappers(systemIndex, methodIds, query) {
    return uniqueBy((systemIndex?.mapperStatements || []).filter(mapper => {
      if (contains(JSON.stringify(mapper), query)) return true;
      for (const methodId of methodIds) {
        if (mapperMatchesMethod(mapper, { id: methodId })) return true;
      }
      return false;
    }), 'id');
  }

  function relatedTables(systemIndex, mapperStatements, query) {
    const mapperTables = new Set(mapperStatements.flatMap(mapper => mapper.tables || []));
    return uniqueBy((systemIndex?.tables || []).filter(table =>
      mapperTables.has(table.name) || contains(JSON.stringify(table), query)
    ), 'name');
  }

  function relatedConfigKeys(systemIndex, methods, externalApis, query) {
    const methodText = methods.map(method => `${method.id} ${method.sourceSnippet || ''}`).join('\n').toLowerCase();
    const externalText = externalApis.map(api => JSON.stringify(api)).join('\n').toLowerCase();
    const directMatches = (systemIndex?.configKeys || []).filter(config => {
      const key = String(config.key || '').toLowerCase();
      return contains(JSON.stringify(config), query)
        || (isSearchableConfigKey(config.key) && methodText.includes(key))
        || (isSearchableConfigKey(config.key) && externalText.includes(key))
        || methods.some(method => configMatchesMethod(config, method));
    });
    const matchedKeys = new Set(directMatches.map(config => String(config.key || '').toLowerCase()).filter(Boolean));
    const sameKeyValues = (systemIndex?.configKeys || []).filter(config => matchedKeys.has(String(config.key || '').toLowerCase()));
    return uniqueBy([...directMatches, ...sameKeyValues], item => `${item.file}:${item.key}`);
  }

  function relatedDependencies(codeIndex, systemIndex, methods, query) {
    const importText = methods.flatMap(method => method.imports || []).join('\n').toLowerCase();
    return uniqueBy((systemIndex?.dependencies || []).filter(dep => {
      const group = String(dep.groupId || '').toLowerCase();
      const artifact = String(dep.artifactId || '').toLowerCase();
      return contains(JSON.stringify(dep), query)
        || (group && importText.includes(group))
        || (artifact && importText.includes(artifact.replace(/-/g, '.')));
    }), item => `${item.groupId}:${item.artifactId}`);
  }

  function relatedMethodFacts(systemIndex, methodIds, query) {
    return uniqueBy((systemIndex?.methodFacts || []).filter(fact =>
      methodIds.has(fact.ownerMethod) || contains(JSON.stringify(fact), query)
    ), fact => fact.id || `${fact.ownerMethod}:${fact.type}:${fact.subtype}:${fact.name}:${fact.source}`);
  }

  function relatedAopAdvices(systemIndex, methodIds, query) {
    return uniqueBy((systemIndex?.aopAdvices || []).filter(advice =>
      methodIds.has(advice.targetMethod) || methodIds.has(advice.ownerMethod) || contains(JSON.stringify(advice), query)
    ), advice => advice.id || `${advice.aspectClass}:${advice.adviceType}:${advice.targetMethod}:${advice.pointcut}`);
  }

  function inferredAopAdvices(methods, systemIndex) {
    const result = [];
    const systemText = JSON.stringify(systemIndex || {});
    const hasHystrixAspect = systemText.includes('HystrixCommandAspect');
    for (const method of methods || []) {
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

  function inferredAsyncFacts(methods) {
    const facts = [];
    for (const method of methods || []) {
      const annotations = method.annotations || [];
      if (annotations.some(annotation => String(annotation).endsWith('.Async') || String(annotation) === 'Async')) {
        facts.push({
          id: `${method.id}:async:annotation`,
          type: 'async',
          subtype: 'annotation',
          name: 'Spring @Async',
          value: null,
          valueKnown: false,
          source: 'annotation',
          evidence: '@Async',
          ownerMethod: method.id,
          file: method.file,
          line: method.startLine,
          confidence: 0.85,
          reason: 'method is annotated as async'
        });
      }
      if (annotations.some(annotation => String(annotation).endsWith('.Scheduled') || String(annotation) === 'Scheduled')) {
        facts.push({
          id: `${method.id}:scheduled`,
          type: 'scheduled-job',
          subtype: 'scheduled',
          name: '@Scheduled',
          value: null,
          valueKnown: false,
          source: 'annotation',
          evidence: '@Scheduled',
          ownerMethod: method.id,
          file: method.file,
          line: method.startLine,
          confidence: 0.9,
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
          value: null,
          valueKnown: false,
          source: 'method-call',
          evidence: `${call.qualifier ? `${call.qualifier}.` : ''}${call.methodName}`,
          ownerMethod: method.id,
          file: method.file,
          line: call.line,
          confidence: 0.65,
          reason: 'standard async API call'
        });
      }
    }
    return facts;
  }

  function inferredListenerFacts(methods) {
    const facts = [];
    for (const method of methods || []) {
      for (const annotation of method.annotations || []) {
        const name = String(annotation).split('.').pop();
        if (!/Listener|Kafka|Rabbit|RocketMQ|StreamListener|JmsListener/.test(name)) continue;
        facts.push({
          id: `${method.id}:mq:consume:${name}`,
          type: 'mq',
          subtype: 'consume',
          name,
          value: null,
          valueKnown: false,
          source: 'annotation',
          evidence: String(annotation),
          ownerMethod: method.id,
          file: method.file,
          line: method.startLine,
          confidence: 0.75,
          reason: 'message listener annotation'
        });
      }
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

  function mapperMatchesMethod(mapper, method) {
    const methodId = method.id || '';
    const className = methodId.split('#')[0];
    const signature = methodId.split('#')[1] || '';
    const methodName = signature.split('(')[0];
    return mapper.namespace === className && mapper.statementId === methodName;
  }

  function configMatchesMethod(config, method) {
    const methodId = method?.id || '';
    for (const accessor of config?.accessorMethods || []) {
      if (accessor.endsWith('(*)')) {
        const prefix = accessor.slice(0, -3);
        if (methodId.startsWith(prefix)) return true;
        if ((method?.calls || []).some(call => String(call.targetMethod || '').startsWith(prefix))) return true;
      } else if (accessor === methodId) {
        return true;
      } else if ((method?.calls || []).some(call => call.targetMethod === accessor)) {
        return true;
      }
    }
    return false;
  }

  function matches(item, query, keys) {
    return keys.some(key => contains(item?.[key], query));
  }

  function isSearchableConfigKey(key) {
    const value = String(key || '').trim();
    if (value.length < 4 || value.length > 120) return false;
    const lower = value.toLowerCase();
    if (['id', 'class', 'name', 'value', 'type', 'ref', 'key', 'http', 'version', 'p'].includes(lower)) return false;
    return value.includes('.') || value.includes('-') || value.includes('_') || value.includes('[');
  }

  function contains(value, query) {
    return query && String(value || '').toLowerCase().includes(query);
  }

  function uniqueBy(items, key) {
    const result = [];
    const seen = new Set();
    const keyFn = typeof key === 'function' ? key : item => item?.[key];
    for (const item of items) {
      const value = keyFn(item);
      if (seen.has(value)) continue;
      seen.add(value);
      result.push(item);
    }
    return result;
  }

  return { analyzeImpact, flattenMethods };
});
