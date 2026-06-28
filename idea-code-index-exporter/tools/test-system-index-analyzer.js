const assert = require('assert');
const { analyzeImpact } = require('./system-index-analyzer');
const { buildKnowledgeGraph } = require('./knowledge-graph-builder');

const codeIndex = {
  files: [{
    path: 'src/A.java',
    imports: ['import com.example.lib.Client;'],
    classes: [{
      id: 'demo.A',
      methods: [{
        id: 'demo.A#entry()',
        name: 'entry',
        signature: 'entry()',
        file: 'src/A.java',
        parameters: [{ name: 'request', type: 'demo.Request' }],
        sourceSnippet: 'config.getProperty("demo.url"); request.getOrgAirport(); mapper.find();',
        calls: [{ targetMethod: 'demo.Mapper#find()', methodName: 'find' }]
      }]
    }]
  }, {
    path: 'src/Mapper.java',
    imports: [],
    classes: [{
      id: 'demo.Mapper',
      methods: [{
        id: 'demo.Mapper#find()',
        name: 'find',
        signature: 'find()',
        file: 'src/Mapper.java',
        sourceSnippet: 'select * from demo_table',
        calls: []
      }]
    }]
  }]
};

const systemIndex = {
  endpoints: [{ method: 'GET', path: '/demo', handler: 'demo.A#entry()', file: 'src/A.java' }],
  externalApis: [{ target: 'http://demo.service/api', caller: 'demo.A#entry()', file: 'src/A.java' }],
  configKeys: [{ key: 'demo.url', value: 'http://demo.service', file: 'app.properties' }],
  methodFacts: [
    { type: 'mq', subtype: 'publish', name: 'demo.topic', value: 'demo.topic', valueKnown: true, source: 'method-call', ownerMethod: 'demo.A#entry()', confidence: 0.7 },
    { type: 'async', subtype: 'submit', name: 'executor.submit', value: null, valueKnown: false, source: 'method-call', ownerMethod: 'demo.A#entry()', reason: 'thread pool target/config may require bean resolution', confidence: 0.65 },
    { type: 'cache', subtype: 'get', name: 'demo:cache:*', value: null, valueKnown: false, source: 'redis-key-expression', ownerMethod: 'demo.A#entry()', reason: 'key suffix is runtime variable', confidence: 0.6 },
    { type: 'transaction', subtype: 'transaction', name: 'Transactional', value: null, valueKnown: false, source: 'annotation', ownerMethod: 'demo.A#entry()', confidence: 0.9 }
  ],
  mapperStatements: [{ namespace: 'demo.Mapper', statementId: 'find', operation: 'select', tables: ['demo_table'], file: 'mapper.xml' }],
  tables: [{ name: 'demo_table', sources: ['mybatis-select:mapper.xml'] }],
  dependencies: [{ groupId: 'com.example', artifactId: 'lib', version: '1.0' }]
};

const result = analyzeImpact(codeIndex, systemIndex, 'entry');

assert.strictEqual(result.seedMethods.length, 1);
assert.ok(result.methods.some(method => method.id === 'demo.Mapper#find()'));
assert.ok(result.endpoints.some(endpoint => endpoint.path === '/demo'));
assert.ok(result.externalApis.some(api => api.target.includes('demo.service')));
assert.ok(result.configKeys.some(config => config.key === 'demo.url'));
assert.ok(result.mapperStatements.some(mapper => mapper.statementId === 'find'));
assert.ok(result.tables.some(table => table.name === 'demo_table'));
assert.ok(result.dependencies.some(dep => dep.artifactId === 'lib'));
assert.strictEqual(result.hierarchy.project.name, 'unknown-project');
assert.ok(result.hierarchy.project.configKeys.some(config => config.key === 'demo.url'));
assert.ok(result.hierarchy.project.tables.some(table => table.name === 'demo_table'));
assert.ok(result.hierarchy.project.dependencies.some(dep => dep.artifactId === 'lib'));
assert.strictEqual(result.hierarchy.project.classes.length, 2);
assert.ok(result.hierarchy.project.classes.some(klass => klass.name === 'demo.A'));
const classNode = result.hierarchy.project.classes.find(klass => klass.name === 'demo.A');
assert.ok(classNode.methods.some(method => method.id === 'demo.A#entry()'));
const methodNode = classNode.methods.find(method => method.id === 'demo.A#entry()');
assert.ok(methodNode.configKeys.some(config => config.key === 'demo.url'));
assert.ok(methodNode.externalApis.some(api => api.target.includes('demo.service')));
assert.ok(methodNode.downstream.some(ref => ref.to === 'demo.Mapper#find()'));
assert.ok(methodNode.unknowns.includes('database not directly found for method'));
assert.ok(methodNode.valueRefs.some(ref => ref.type === 'config' && ref.name === 'demo.url' && ref.value === 'http://demo.service'));
assert.ok(methodNode.valueRefs.some(ref => ref.type === 'input' && ref.name === 'request' && ref.source === 'method-parameter'));
assert.ok(methodNode.valueRefs.some(ref => ref.type === 'input' && ref.name === 'request.orgAirport' && ref.source === 'method-parameter'));
assert.ok(methodNode.valueRefs.some(ref => ref.type === 'external-api' && ref.name.includes('demo.service')));
assert.ok(!methodNode.valueRefs.some(ref => ref.type === 'dependency'));
assert.ok(methodNode.valueRefs.some(ref => ref.type === 'mq' && ref.name === 'demo.topic'));
assert.ok(methodNode.valueRefs.some(ref => ref.type === 'async' && ref.source === 'method-call'));
assert.ok(methodNode.valueRefs.some(ref => ref.type === 'cache' && ref.source === 'redis-key-expression'));
assert.ok(methodNode.valueRefs.some(ref => ref.type === 'transaction'));
assert.ok(methodNode.valueRefs.some(ref => ref.type === 'unknown' && ref.valueKnown === false));
assert.ok(methodNode.dataResources.some(resource => resource.type === 'redis-operation' && resource.name === 'demo:cache:*'));
assert.strictEqual(result.hierarchy.project.interfaces.length, 1);
assert.strictEqual(result.hierarchy.project.interfaces[0].path, '/demo');
assert.ok(result.hierarchy.project.interfaces[0].classes.some(klass => klass.name === 'demo.A'));
assert.ok(result.hierarchy.project.interfaces[0].classes[0].methods.some(method => method.id === 'demo.A#entry()'));

const endpointFirst = analyzeImpact({
  files: [{
    path: 'src/Controller.java',
    classes: [{ id: 'demo.Controller', methods: [{ id: 'demo.Controller#realTime()', name: 'realTime', signature: 'realTime()', file: 'src/Controller.java', calls: [] }] }]
  }, {
    path: 'src/Test.java',
    classes: [{ id: 'demo.Test', methods: [{ id: 'demo.Test#main()', name: 'main', signature: 'main()', file: 'src/Test.java', sourceSnippet: 'GET /query/realTime', calls: [] }] }]
  }]
}, {
  endpoints: [{ method: 'GET', path: '/query/realTime', handler: 'demo.Controller#realTime()', file: 'src/Controller.java' }],
  externalApis: [{ target: 'http://example/query/realTime', caller: 'demo.Test#main()', file: 'src/Test.java' }],
  configKeys: [],
  mapperStatements: [],
  tables: [],
  dependencies: []
}, '/query/realTime');
assert.deepStrictEqual(endpointFirst.seedMethods.map(method => method.id), ['demo.Controller#realTime()']);

const accessorConfig = analyzeImpact({
  files: [{
    path: 'src/SystemConfig.java',
    classes: [{ id: 'demo.SystemConfig', methods: [{ id: 'demo.SystemConfig#isAvByAvhDuration()', name: 'isAvByAvhDuration', signature: 'isAvByAvhDuration()', file: 'src/SystemConfig.java', calls: [] }] }]
  }]
}, {
  endpoints: [],
  externalApis: [],
  configKeys: [{
    key: 'av.byAvh.duration',
    value: 'true',
    file: 'src/SystemConfig.java',
    source: 'java-value-annotation',
    ownerClass: 'demo.SystemConfig',
    ownerField: 'avByAvhDuration',
    accessorMethods: ['demo.SystemConfig#isAvByAvhDuration()']
  }],
  mapperStatements: [],
  tables: [],
  dependencies: []
}, 'isAvByAvhDuration');
assert.ok(accessorConfig.configKeys.some(config => config.key === 'av.byAvh.duration'));

const deepConfig = analyzeImpact({
  files: [{
    path: 'src/Controller.java',
    classes: [{ id: 'demo.Controller', methods: [{ id: 'demo.Controller#entry()', name: 'entry', signature: 'entry()', file: 'src/Controller.java', calls: [{ targetMethod: 'demo.A#one()', methodName: 'one' }] }] }]
  }, {
    path: 'src/A.java',
    classes: [{ id: 'demo.A', methods: [
      { id: 'demo.A#one()', name: 'one', signature: 'one()', file: 'src/A.java', calls: [{ targetMethod: 'demo.B#two()', methodName: 'two' }] },
      { id: 'demo.B#two()', name: 'two', signature: 'two()', file: 'src/A.java', calls: [{ targetMethod: 'demo.C#three()', methodName: 'three' }] },
      { id: 'demo.C#three()', name: 'three', signature: 'three()', file: 'src/A.java', calls: [{ targetMethod: 'demo.D#four()', methodName: 'four' }] },
      { id: 'demo.D#four()', name: 'four', signature: 'four()', file: 'src/A.java', calls: [{ targetMethod: 'demo.SystemConfig#isAvhDisabled()', methodName: 'isAvhDisabled' }] },
      { id: 'demo.SystemConfig#isAvhDisabled()', name: 'isAvhDisabled', signature: 'isAvhDisabled()', file: 'src/SystemConfig.java', calls: [{ targetMethod: 'demo.A#one()', methodName: 'one' }] }
    ] }]
  }]
}, {
  endpoints: [{ method: 'GET', path: '/deep', handler: 'demo.Controller#entry()', file: 'src/Controller.java' }],
  externalApis: [],
  configKeys: [{
    key: 'av.avh.disabled',
    value: 'false',
    file: 'src/SystemConfig.java',
    source: 'java-value-annotation',
    ownerClass: 'demo.SystemConfig',
    ownerField: 'avhDisabled',
    accessorMethods: ['demo.SystemConfig#isAvhDisabled()']
  }, {
    key: 'av.avh.disabled',
    value: 'true',
    file: 'vars/vars.local.properties',
    source: 'config-file',
    accessorMethods: []
  }],
  mapperStatements: [],
  tables: [],
  dependencies: []
}, '/deep');
assert.ok(deepConfig.configKeys.some(config => config.key === 'av.avh.disabled'));
assert.ok(deepConfig.configKeys.some(config => config.file === 'vars/vars.local.properties' && config.value === 'true'));
assert.ok(deepConfig.methods.some(method => method.id === 'demo.SystemConfig#isAvhDisabled()'));

const externalAndAop = analyzeImpact({
  files: [{
    path: 'src/SearchAvhService.java',
    imports: ['import com.example.idl.aex.avh.service.QueryAvhService;'],
    classes: [{ id: 'demo.SearchAvhService', methods: [{
      id: 'demo.SearchAvhService#queryAvh(demo.SearchAvhRequest, String)',
      name: 'queryAvh',
      signature: 'queryAvh(demo.SearchAvhRequest, String)',
      file: 'src/SearchAvhService.java',
      sourceSnippet: 'newQueryAvhService.queryAvh(aexRequest);',
      calls: [{
        methodName: 'queryAvh',
        qualifier: 'newQueryAvhService',
        targetMethod: 'com.example.idl.aex.avh.service.QueryAvhService.Iface#queryAvh(com.example.idl.aex.avh.model.QueryAvhRequest)',
        line: 47
      }]
    }] }]
  }]
}, {
  endpoints: [],
  externalApis: [{
    id: 'demo.SearchAvhService#queryAvh(demo.SearchAvhRequest, String) -> com.example.idl.aex.avh.service.QueryAvhService.Iface#queryAvh(com.example.idl.aex.avh.model.QueryAvhRequest) @ 47',
    target: 'com.example.idl.aex.avh.service.QueryAvhService.Iface#queryAvh(com.example.idl.aex.avh.model.QueryAvhRequest)',
    source: 'external-jar-api',
    caller: 'demo.SearchAvhService#queryAvh(demo.SearchAvhRequest, String)',
    callMethod: 'com.example.idl.aex.avh.service.QueryAvhService.Iface#queryAvh(com.example.idl.aex.avh.model.QueryAvhRequest)',
    file: 'src/SearchAvhService.java',
    line: 47,
    confidence: 0.72,
    fallbackReason: 'url-unresolved-external-jar'
  }],
  aopAdvices: [{
    id: 'aop:hystrix:demo.SearchAvhService#queryAvh(demo.SearchAvhRequest, String)',
    adviceType: 'around',
    aspectClass: 'com.netflix.hystrix.contrib.javanica.aop.aspectj.HystrixCommandAspect',
    targetMethod: 'demo.SearchAvhService#queryAvh(demo.SearchAvhRequest, String)',
    source: 'annotation',
    evidence: '@HystrixCommand',
    file: 'src/SearchAvhService.java',
    line: 12,
    confidence: 0.8,
    reason: 'method annotation is handled by framework aspect'
  }],
  configKeys: [],
  mapperStatements: [],
  tables: [],
  dependencies: []
}, 'queryAvh');
const externalMethod = externalAndAop.hierarchy.project.classes[0].methods[0];
assert.ok(externalMethod.externalApis.some(api => api.source === 'external-jar-api' && api.target.includes('QueryAvhService.Iface#queryAvh')));
assert.ok(externalMethod.aopAdvices.some(advice => advice.aspectClass.includes('HystrixCommandAspect')));

const knowledgeGraph = buildKnowledgeGraph({
  projectName: 'demo-project',
  files: [{
    path: 'src/Controller.java',
    classes: [{ id: 'demo.Controller', qualifiedName: 'demo.Controller', methods: [{
      id: 'demo.Controller#entry()',
      name: 'entry',
      signature: 'entry()',
      file: 'src/Controller.java',
      sourceSnippet: 'service.queryAvh(request);',
      calls: [{ targetMethod: 'demo.SearchAvhService#queryAvh(demo.SearchAvhRequest, String)', methodName: 'queryAvh', line: 10 }]
    }] }]
  }, {
    path: 'src/SearchAvhService.java',
    imports: ['import com.example.idl.aex.avh.service.QueryAvhService;'],
    classes: [{ id: 'demo.SearchAvhService', qualifiedName: 'demo.SearchAvhService', methods: [{
      id: 'demo.SearchAvhService#queryAvh(demo.SearchAvhRequest, String)',
      name: 'queryAvh',
      signature: 'queryAvh(demo.SearchAvhRequest, String)',
      file: 'src/SearchAvhService.java',
      sourceSnippet: '@HystrixCommand newQueryAvhService.queryAvh(aexRequest); config.isAvhDisabled();',
      calls: [{
        methodName: 'queryAvh',
        qualifier: 'newQueryAvhService',
        targetMethod: 'com.example.idl.aex.avh.service.QueryAvhService.Iface#queryAvh(com.example.idl.aex.avh.model.QueryAvhRequest)',
        line: 47
      }, {
        methodName: 'isAvhDisabled',
        qualifier: 'config',
        targetMethod: 'demo.SystemConfig#isAvhDisabled()',
        line: 48
      }]
    }] }]
  }, {
    path: 'src/SystemConfig.java',
    classes: [{ id: 'demo.SystemConfig', qualifiedName: 'demo.SystemConfig', methods: [{
      id: 'demo.SystemConfig#isAvhDisabled()',
      name: 'isAvhDisabled',
      signature: 'isAvhDisabled()',
      file: 'src/SystemConfig.java',
      calls: []
    }] }]
  }]
}, {
  projectName: 'demo-project',
  endpoints: [{ method: 'GET', path: '/query/realTime', handler: 'demo.Controller#entry()', id: 'GET /query/realTime demo.Controller#entry()' }],
  configKeys: [{
    key: 'av.avh.disabled',
    value: 'false',
    file: 'src/SystemConfig.java',
    source: 'java-value-annotation',
    accessorMethods: ['demo.SystemConfig#isAvhDisabled()']
  }, {
    key: 'av.avh.disabled',
    value: 'true',
    file: 'vars/vars.local.properties',
    source: 'config-file',
    accessorMethods: []
  }],
  methodFacts: [{
    id: 'redis-demo',
    type: 'cache',
    subtype: 'get',
    name: 'jedis.hgetAll',
    value: null,
    valueKnown: false,
    ownerMethod: 'demo.SearchAvhService#queryAvh(demo.SearchAvhRequest, String)',
    evidence: 'jedis.hgetAll(key)',
    confidence: 0.7
  }],
  mapperStatements: [],
  tables: [],
  dependencies: []
});
assert.ok(knowledgeGraph.nodes.some(node => node.type === 'ExternalApi' && node.label.includes('QueryAvhService.Iface#queryAvh')));
assert.ok(knowledgeGraph.edges.some(edge => edge.type === 'CALLS_EXTERNAL_IDL'));
assert.ok(knowledgeGraph.edges.some(edge => edge.type === 'READS_CONFIG'));
assert.ok(knowledgeGraph.nodes.some(node => node.type === 'ConfigValue' && node.properties.file === 'vars/vars.local.properties' && node.properties.value === 'true'));
assert.ok(knowledgeGraph.edges.some(edge => edge.type === 'USES_REDIS'));
assert.ok(knowledgeGraph.edges.some(edge => edge.type === 'ENHANCED_BY_AOP'));

const asyncQueueImpact = analyzeImpact({
  files: [{
    path: 'src/Service.java',
    classes: [{ id: 'demo.Service', methods: [{
      id: 'demo.Service#entry()',
      name: 'entry',
      signature: 'entry()',
      file: 'src/Service.java',
      calls: [{ methodName: 'offer', qualifier: 'recordQueueHandler', targetMethod: 'demo.AsyncHandler#offer(java.lang.Object)', line: 10 }]
    }] }]
  }, {
    path: 'src/RecordQueueHandler.java',
    classes: [{ id: 'demo.RecordQueueHandler', methods: [{
      id: 'demo.RecordQueueHandler#execute(demo.Record)',
      name: 'execute',
      signature: 'execute(demo.Record)',
      file: 'src/RecordQueueHandler.java',
      calls: [{ methodName: 'saveLogs', qualifier: 'recordDao', targetMethod: 'demo.RecordDao#saveLogs(demo.Record)', line: 20 }]
    }] }]
  }, {
    path: 'src/RecordDao.java',
    classes: [{ id: 'demo.RecordDao', methods: [{
      id: 'demo.RecordDao#saveLogs(demo.Record)',
      name: 'saveLogs',
      signature: 'saveLogs(demo.Record)',
      file: 'src/RecordDao.java',
      calls: [{ methodName: 'saveLogs', qualifier: 'recordMapper', targetMethod: 'demo.RecordMapper#saveLogs(demo.Record)', line: 30 }]
    }] }]
  }, {
    path: 'src/RecordMapper.java',
    classes: [{ id: 'demo.RecordMapper', methods: [{
      id: 'demo.RecordMapper#saveLogs(demo.Record)',
      name: 'saveLogs',
      signature: 'saveLogs(demo.Record)',
      file: 'src/RecordMapper.java',
      calls: []
    }] }]
  }]
}, {
  endpoints: [{ method: 'GET', path: '/async', handler: 'demo.Service#entry()', file: 'src/Service.java' }],
  externalApis: [],
  configKeys: [],
  mapperStatements: [{ id: 'mapper:saveLogs', namespace: 'demo.RecordMapper', statementId: 'saveLogs', operation: 'insert', tables: ['record_table'], file: 'mapper.xml' }],
  tables: [{ name: 'record_table', sources: ['mybatis-insert:mapper.xml'] }],
  dependencies: []
}, '/async');
assert.ok(asyncQueueImpact.methods.some(method => method.id === 'demo.RecordQueueHandler#execute(demo.Record)'));
assert.ok(asyncQueueImpact.methods.some(method => method.id === 'demo.RecordMapper#saveLogs(demo.Record)'));
assert.ok(asyncQueueImpact.mapperStatements.some(mapper => mapper.statementId === 'saveLogs'));
assert.ok(asyncQueueImpact.tables.some(table => table.name === 'record_table'));

const asyncFacts = analyzeImpact({
  files: [{
    path: 'src/AsyncDemo.java',
    classes: [{ id: 'demo.AsyncDemo', methods: [{
      id: 'demo.AsyncDemo#entry()',
      name: 'entry',
      signature: 'entry()',
      file: 'src/AsyncDemo.java',
      annotations: ['org.springframework.scheduling.annotation.Async'],
      calls: [
        { methodName: 'submit', qualifier: 'executorService', targetMethod: 'java.util.concurrent.ExecutorService#submit(java.lang.Runnable)', line: 10 },
        { methodName: 'runAsync', qualifier: 'CompletableFuture', targetMethod: 'java.util.concurrent.CompletableFuture#runAsync(java.lang.Runnable)', line: 11 }
      ]
    }, {
      id: 'demo.AsyncDemo#scheduled()',
      name: 'scheduled',
      signature: 'scheduled()',
      file: 'src/AsyncDemo.java',
      annotations: ['org.springframework.scheduling.annotation.Scheduled'],
      calls: []
    }, {
      id: 'demo.AsyncDemo#consume(java.lang.String)',
      name: 'consume',
      signature: 'consume(java.lang.String)',
      file: 'src/AsyncDemo.java',
      annotations: ['org.springframework.kafka.annotation.KafkaListener'],
      calls: []
    }] }]
  }]
}, {
  endpoints: [],
  externalApis: [],
  configKeys: [],
  mapperStatements: [],
  tables: [],
  dependencies: []
}, 'AsyncDemo');
assert.ok(asyncFacts.methodFacts.some(fact => fact.type === 'async' && fact.subtype === 'annotation'));
assert.ok(asyncFacts.methodFacts.some(fact => fact.type === 'async' && fact.subtype === 'submit' && fact.name.includes('executorService.submit')));
assert.ok(asyncFacts.methodFacts.some(fact => fact.type === 'scheduled-job'));
assert.ok(asyncFacts.methodFacts.some(fact => fact.type === 'mq' && fact.subtype === 'consume'));

const asyncFactsGraph = buildKnowledgeGraph({
  projectName: 'async-demo',
  files: [{
    path: 'src/AsyncDemo.java',
    classes: [{ id: 'demo.AsyncDemo', qualifiedName: 'demo.AsyncDemo', methods: [{
      id: 'demo.AsyncDemo#entry()',
      name: 'entry',
      signature: 'entry()',
      file: 'src/AsyncDemo.java',
      annotations: ['org.springframework.scheduling.annotation.Async'],
      calls: [{ methodName: 'submit', qualifier: 'executorService', targetMethod: 'java.util.concurrent.ExecutorService#submit(java.lang.Runnable)', line: 10 }]
    }, {
      id: 'demo.AsyncDemo#scheduled()',
      name: 'scheduled',
      signature: 'scheduled()',
      file: 'src/AsyncDemo.java',
      annotations: ['org.springframework.scheduling.annotation.Scheduled'],
      calls: []
    }, {
      id: 'demo.AsyncDemo#consume(java.lang.String)',
      name: 'consume',
      signature: 'consume(java.lang.String)',
      file: 'src/AsyncDemo.java',
      annotations: ['org.springframework.kafka.annotation.KafkaListener'],
      calls: []
    }] }]
  }]
}, { endpoints: [], configKeys: [], mapperStatements: [], tables: [], dependencies: [] });
assert.ok(asyncFactsGraph.edges.some(edge => edge.type === 'ASYNC_METHOD'));
assert.ok(asyncFactsGraph.edges.some(edge => edge.type === 'SUBMITS_ASYNC'));
assert.ok(asyncFactsGraph.edges.some(edge => edge.type === 'SCHEDULED_ENTRY'));
assert.ok(asyncFactsGraph.edges.some(edge => edge.type === 'CONSUMES_MQ'));

console.log('system-index-analyzer OK');
