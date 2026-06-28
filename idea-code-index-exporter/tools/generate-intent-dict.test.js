const assert = require('node:assert/strict');
const test = require('node:test');

const {
  buildGeneratedIntents,
  mergeManualIntents,
  buildIntentDictionary
} = require('./generate-intent-dict');

const seed = {
  schemaVersion: '0.1.0',
  entries: [
    {
      entryId: 'endpoint:GET /query:com.tuniu.avd.web.api.AvApi#query(com.tuniu.avd.request.AvRequest)',
      entryType: 'endpoint',
      methodLabel: 'com.tuniu.avd.web.api.AvApi#query(com.tuniu.avd.request.AvRequest)',
      className: 'com.tuniu.avd.web.api.AvApi',
      methodName: 'query',
      endpoint: 'GET /query',
      path: '/query',
      httpMethod: 'GET',
      annotations: ['@GetMapping("/query")'],
      javadoc: '航班查询接口',
      parameterTypes: ['com.tuniu.avd.request.AvRequest'],
      returnType: 'com.tuniu.avd.response.AvResponse',
      calledMethods: ['com.tuniu.avd.service.AvService#query(com.tuniu.avd.request.AvRequest)'],
      relatedTables: ['av_flight'],
      relatedConfigs: ['rest.aft.url'],
      methodFacts: [],
      tokenHints: ['av', 'api', 'query', 'request', 'flight']
    },
    {
      entryId: 'endpoint:GET /seat/query:com.tuniu.avd.web.api.SeatApi#qrySeat(com.tuniu.avd.request.SeatRequest)',
      entryType: 'endpoint',
      methodLabel: 'com.tuniu.avd.web.api.SeatApi#qrySeat(com.tuniu.avd.request.SeatRequest)',
      className: 'com.tuniu.avd.web.api.SeatApi',
      methodName: 'qrySeat',
      endpoint: 'GET /seat/query',
      path: '/seat/query',
      httpMethod: 'GET',
      annotations: ['@GetMapping("/seat/query")'],
      javadoc: '',
      parameterTypes: ['com.tuniu.avd.request.SeatRequest'],
      returnType: 'com.tuniu.avd.response.SeatResponse',
      calledMethods: [],
      relatedTables: [],
      relatedConfigs: [],
      methodFacts: [],
      tokenHints: ['seat', 'qry', 'query']
    }
  ]
};

test('buildGeneratedIntents creates endpoint intents from seed entries', () => {
  const intents = buildGeneratedIntents(seed);

  assert.equal(intents.length, 2);
  assert.equal(intents[0].intent, '航班查询接口');
  assert.equal(intents[0].scope, 'endpoint');
  assert.equal(intents[0].intentType, 'QUERY');
  // keywords 现在包含从 intent name 自动提取的中文词 + 原 tokenHints
  assert.deepEqual(intents[0].keywords, ['航班查询', 'av', 'api', 'query', 'request', 'flight']);
  assert.equal(intents[0].entryPoints[0].methodLabel, seed.entries[0].methodLabel);
  assert.equal(intents[0].entryPoints[0].endpoint, 'GET /query');
  assert.equal(intents[0].relatedTables[0], 'av_flight');
});

test('mergeManualIntents lets reviewed manual entries override generated entries', () => {
  const generated = buildGeneratedIntents(seed);
  const manual = [
    {
      intent: '航班查询接口',
      intentType: 'QUERY',
      scope: 'endpoint',
      synonyms: ['AV 查询'],
      keywords: ['航班', 'av'],
      entryPoints: [
        {
          methodLabel: seed.entries[0].methodLabel,
          endpoint: 'GET /query',
          entryType: 'endpoint',
          role: '主入口',
          confidence: 1,
          evidence: ['manual']
        }
      ],
      relatedTables: ['manual_table'],
      relatedConfigs: [],
      source: 'manual',
      reviewStatus: 'reviewed'
    }
  ];

  const merged = mergeManualIntents(generated, manual);
  const intent = merged.find(item => item.intent === '航班查询接口');

  assert.equal(intent.source, 'manual');
  assert.equal(intent.reviewStatus, 'reviewed');
  assert.deepEqual(intent.keywords, ['航班', 'av']);
  assert.deepEqual(intent.relatedTables, ['manual_table']);
  assert.equal(intent.entryPoints.length, 1);
});

test('buildIntentDictionary deduplicates entry points across generated and manual additions', () => {
  const manual = [
    {
      intent: '余位查询',
      intentType: 'QUERY',
      scope: 'business',
      synonyms: ['座位查询'],
      keywords: ['余位', 'seat'],
      entryPoints: [
        {
          methodLabel: seed.entries[1].methodLabel,
          endpoint: 'GET /seat/query',
          entryType: 'endpoint',
          role: '主入口',
          confidence: 1,
          evidence: ['manual']
        },
        {
          methodLabel: seed.entries[1].methodLabel,
          endpoint: 'GET /seat/query',
          entryType: 'endpoint',
          role: '相关入口',
          confidence: 0.8,
          evidence: ['manual']
        }
      ],
      relatedTables: [],
      relatedConfigs: [],
      source: 'manual',
      reviewStatus: 'reviewed'
    }
  ];

  const result = buildIntentDictionary({ seed, manual });
  const businessIntent = result.intents.find(item => item.intent === '余位查询');

  assert.equal(result.summary.intents, 3);
  assert.equal(businessIntent.entryPoints.length, 1);
  assert.equal(businessIntent.entryPoints[0].role, '主入口');
});

test('buildIntentDictionary lets llm intents replace rule intents for the same method', () => {
  const llmIntents = [
    {
      intent: '余位查询',
      intentType: 'QUERY',
      scope: 'business',
      synonyms: ['座位查询'],
      keywords: ['余位', 'seat'],
      entryPoints: [
        {
          methodLabel: seed.entries[0].methodLabel,
          endpoint: 'GET /query',
          entryType: 'endpoint',
          role: '主入口',
          confidence: 0.86,
          evidence: ['llm']
        }
      ],
      relatedTables: ['av_flight'],
      relatedConfigs: [],
      source: 'llm-generated',
      reviewStatus: 'unreviewed'
    }
  ];

  const result = buildIntentDictionary({ seed, llmIntents });

  assert.ok(result.intents.some(intent => intent.intent === '余位查询' && intent.source === 'llm-generated'));
  assert.ok(!result.intents.some(intent => intent.intent === '航班查询接口' && intent.source === 'rule-generated'));
});
