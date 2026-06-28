const assert = require('node:assert/strict');
const test = require('node:test');

const {
  buildContext,
  buildEndpointDocs
} = require('./build-semantic-documents');

test('endpoint semantic docs expose v1 fields and use intent dictionary terms', () => {
  const codeIndex = {
    projectName: 'demo',
    files: [
      {
        path: 'src/main/java/demo/AvApi.java',
        imports: [],
        classes: [
          {
            id: 'demo.AvApi',
            qualifiedName: 'demo.AvApi',
            methods: [
              {
                id: 'demo.AvApi#query(demo.AvRequest)',
                name: 'query',
                signature: 'query(demo.AvRequest)',
                returnType: 'demo.AvResponse',
                file: 'src/main/java/demo/AvApi.java',
                startLine: 10,
                sourceSnippet: 'public AvResponse query(AvRequest request) { return service.query(request); }',
                parameters: [{ name: 'request', type: 'demo.AvRequest' }],
                annotations: [],
                calls: [{ methodName: 'query', targetMethod: 'demo.AvService#query(demo.AvRequest)' }]
              }
            ],
            innerClasses: []
          }
        ]
      }
    ]
  };
  const systemIndex = {
    projectName: 'demo',
    endpoints: [
      {
        id: 'GET /query demo.AvApi#query(demo.AvRequest)',
        method: 'GET',
        path: '/query',
        handler: 'demo.AvApi#query(demo.AvRequest)',
        className: 'demo.AvApi',
        file: 'src/main/java/demo/AvApi.java',
        line: 10
      }
    ],
    externalApis: [],
    methodFacts: [],
    mapperStatements: [],
    tables: [],
    configKeys: [
      {
        key: 'av.query.enabled',
        value: 'true',
        file: 'application.yml',
        accessorMethods: ['demo.AvApi#query(demo.AvRequest)']
      }
    ]
  };
  const graph = { nodes: [], edges: [] };
  const intentDict = {
    intents: [
      {
        intent: '余位查询',
        synonyms: ['座位查询'],
        keywords: ['余位', 'seat'],
        entryPoints: [
          {
            methodLabel: 'demo.AvApi#query(demo.AvRequest)',
            endpoint: 'GET /query'
          }
        ]
      }
    ]
  };

  const ctx = buildContext(codeIndex, systemIndex, graph, { terms: [] }, { overrides: [] }, intentDict);
  const docs = buildEndpointDocs(ctx);
  const identity = docs.find(doc => doc.docType === 'identity-doc');

  assert.equal(identity.schemaVersion, '1.0');
  assert.equal(identity.nodeType, 'Endpoint');
  assert.equal(identity.title, '余位查询接口');
  assert.match(identity.summary, /GET \/query/);
  assert.deepEqual(identity.relatedEndpoints, ['GET /query']);
  assert.deepEqual(identity.relatedMethods, ['demo.AvApi#query(demo.AvRequest)', 'demo.AvService#query(demo.AvRequest)']);
  assert.deepEqual(identity.relatedConfigs, ['av.query.enabled']);
  assert.ok(identity.businessTerms.includes('余位查询'));
  assert.ok(identity.businessTerms.includes('seat'));
  assert.ok(identity.questionExamples.some(item => item.includes('余位查询')));
});
