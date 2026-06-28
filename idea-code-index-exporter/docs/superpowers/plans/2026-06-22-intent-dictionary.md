# Intent Dictionary Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add an intent seed export to the IDEA plugin and a local script that builds `intent_dict.json` from seeds plus manual overrides.

**Architecture:** The plugin exports deterministic `intent_seed.json` facts from PSI. A Node.js script turns those facts into rule-generated intent entries and merges optional manual entries. LLM enhancement is intentionally left as a later replaceable step around the same JSON schema.

**Tech Stack:** Java 21, IntelliJ PSI APIs, CommonJS Node.js scripts, Node built-in test runner.

---

### Task 1: Script Tests

**Files:**
- Create: `tools/generate-intent-dict.test.js`

- [ ] Write Node tests for seed-to-intent conversion, manual override precedence, and entry point de-duplication.
- [ ] Run `node --test tools/generate-intent-dict.test.js` and verify it fails because the script does not exist yet.

### Task 2: Intent Dictionary Script

**Files:**
- Create: `tools/generate-intent-dict.js`

- [ ] Export pure functions for `buildGeneratedIntents`, `mergeManualIntents`, and `buildIntentDictionary`.
- [ ] Implement CLI mode that reads project JSON files and writes `.ai-knowledge/intent_dict.generated.json` plus `intent_dict.json`.
- [ ] Run `node --test tools/generate-intent-dict.test.js` and verify it passes.

### Task 3: IDEA Intent Seed Exporter

**Files:**
- Create: `src/main/java/com/codex/codeindex/IntentSeedExporter.java`
- Modify: `src/main/java/com/codex/codeindex/ExportCodeIndexAction.java`

- [ ] Add a PSI exporter that writes endpoint, service-like, MQ, scheduled, and async entry seeds.
- [ ] Include method labels, annotations, JavaDoc, parameters, return type, source snippet, calls, token hints, and evidence sources.
- [ ] Wire the action to write `intent_seed.json` alongside the existing three files.

### Task 4: Documentation and Verification

**Files:**
- Modify: `README.md`

- [ ] Document the new files and generation command.
- [ ] Run `./gradlew build`.
- [ ] Run `node --test tools/generate-intent-dict.test.js`.
