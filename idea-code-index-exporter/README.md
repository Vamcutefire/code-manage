# Code Index Exporter

Minimal IntelliJ IDEA plugin that exports Java PSI facts from the currently opened project to local JSON files for code search, graph import, and intent dictionary generation.

## What It Exports

- Project name, base path, and current Git commit
- Java source files under project source roots
- Module, source root, package, and imports
- Classes, interfaces, enums, records, and annotations
- Fields and methods with source line ranges
- Method calls resolved through IntelliJ PSI when possible
- Confidence metadata for resolved and unresolved calls
- Spring MVC endpoint facts, config keys, tables, mapper statements, external calls, and method facts
- Intent seed entries for business-term mapping workflows

## Run From IntelliJ IDEA

1. Open this directory as a Gradle project:
   `D:\corn\idea-code-index-exporter`
2. Let Gradle import the project and download the IntelliJ Platform SDK.
3. Run the Gradle task:
   `runIde`
4. In the launched sandbox IDEA, open the Java project you want to index.
5. Wait until IDEA indexing finishes.
6. Use:
   `Tools -> Export Code Index`
7. The plugin writes:
   - `<opened-project>/code_index.json`
   - `<opened-project>/system_index.json`
   - `<opened-project>/knowledge_graph.json`
   - `<opened-project>/intent_seed.json`
   - `<opened-project>/external_calls.json`
   - `<opened-project>/config_catalog.json`

`external_calls.json` and `config_catalog.json` are exported directly from IDEA as deterministic static facts. Runtime-only values are marked as `unknown` or `candidate`; the plugin does not mark configuration values as `confirmed`.

## Intent Dictionary

The plugin exports `intent_seed.json` as deterministic static evidence. It does not call an LLM from inside IDEA.

Use the local scripts to build AI knowledge artifacts after exporting the deterministic index files.

### Quick Start: One-Command Build

```bash
node tools/build-all.js /path/to/opened-project [--with-llm] [--eval]
```

This runs all steps in sequence:
1. `init-ai-knowledge` — initialize `.ai-knowledge/` directory (glossary, overrides, corrections, eval queries)
2. `generate-intent-dict` — generate `intent_dict.json` (rule-based, optional LLM enhancement)
3. `build-semantic-documents` — generate `semantic_documents.json`
4. `eval-semantic-recall` — run recall evaluation (optional, `--eval`)

### Step-by-Step Build

**Initialize AI knowledge directory:**

```bash
node tools/init-ai-knowledge.js /path/to/opened-project
```

Writes:
- `<opened-project>/.ai-knowledge/system_profile.json`
- `<opened-project>/.ai-knowledge/business_glossary.json` (auto-scanned from code_index)
- `<opened-project>/.ai-knowledge/semantic_overrides.json`
- `<opened-project>/.ai-knowledge/human_corrections.json`
- `<opened-project>/.ai-knowledge/recall_eval_queries.json`

**Generate the intent dictionary:**

```bash
node tools/generate-intent-dict.js /path/to/opened-project
```

Writes:
- `<opened-project>/.ai-knowledge/intent_dict.generated.json`
- `<opened-project>/intent_dict.json`

Optional manual overrides can be placed in either:

- `<opened-project>/intent_dict.manual.json`
- `<opened-project>/.ai-knowledge/intent_dict.manual.json`

Manual entries override generated entries with the same `scope + intent`, and duplicate entry points are removed by `methodLabel + endpoint`.

**Generate semantic search documents:**

```bash
node tools/build-semantic-documents.js /path/to/opened-project
```

Writes:
- `<opened-project>/.ai-knowledge/semantic_documents.json`

**Optional: LLM-enhanced intent dictionary:**

```bash
OPENAI_API_KEY=sk-xxx \
OPENAI_BASE_URL=https://openai.tuniu.com \
INTENT_LLM_MODEL=deepseek-v4-flash \
node tools/generate-intent-dict-llm.js /path/to/opened-project

node tools/generate-intent-dict.js /path/to/opened-project --with-llm
```

This adds:
- `<opened-project>/.ai-knowledge/intent_dict.llm.json`
- `<opened-project>/intent_dict.json` merged with priority `manual > llm-generated > rule-generated`

### Other Tools

| Tool | Purpose |
|---|---|
| `query-semantic-documents.js` | Local semantic document search (no Qdrant dependency) |
| `eval-semantic-recall.js` | Recall evaluation using `recall_eval_queries.json` |
| `write-requirement-case.js` | Save requirement case + impact report |
| `build-rag-context.js` | Build RAG context for a single query |
| `pr-graph-friendly-check.js` | Check if code follows graph-friendly conventions |
| `system-index-analyzer.js` | Analyze system index for impact assessment |

### Deprecated

- `generate-knowledge-graph.js` and `knowledge-graph-builder.js` — superseded by the IDEA plugin's `KnowledgeGraphExporter.java` which produces richer graph data (Parameter/Field/Annotation/SemanticTag nodes, node properties). Use `Tools → Export Code Index` in IDEA instead.

## Build

```powershell
gradle buildPlugin
```

This machine currently does not have a global `gradle` command, so use IntelliJ's Gradle integration or install/use a Gradle wrapper before building from terminal.

## Next Steps

- Add LLM enhancement around `intent_seed.json` to improve Chinese business terms and synonyms.
- Learn business intent mappings from Jira or incident titles.
- Export external library classes and methods separately.
- Send the JSON to Postgres, Neo4j, or Elasticsearch instead of only writing a local file.
