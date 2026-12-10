# Retro Guardrails Implementation Plan

> **For agentic workers:** Execute the four tasks in parallel only within the disjoint write sets listed below. Preserve pre-existing edits. Do not commit. The orchestrator runs shared Gradle verification after integration.

**Goal:** Make AllView UI-token, Android integration-test, reader-persistence, and design-documentation expectations repeatable and CI-verifiable.

**Architecture:** Add a JVM source audit with an occurrence-sensitive baseline; run instrumentation on API 34 in both workflows; add real-storage startup/resume coverage; clarify the canonical design spec and decision-update process. No app runtime behavior or dependencies change.

**Tech Stack:** Kotlin/JUnit 4, existing AndroidX instrumentation/Compose tests, GitHub Actions, Markdown.

**Spec:** `docs/superpowers/specs/2026-12-10-retro-guardrails.md`

## Global Constraints

- Preserve the local-first, read-only product scope and all pre-existing uncommitted work.
- No dependencies, product behavior changes, commits, reset, stash, or overwrites of unrelated edits.
- Keep write sets disjoint; no parallel Gradle invocations.
- Only `ui/Design.kt` and `ui/Theme.kt` may be excluded from the UI source audit as token definitions.
- CI emulator API level is 34; preserve JVM tests, release assembly, and artifacts.

## Review Focus

- Existing raw UI token usage is grandfathered only through an occurrence-sensitive baseline and cannot increase; newly added Kotlin UI files are scanned.
- Comments/literals do not create misleading scanner failures or blind spots.
- Workflows launch an API 34 emulator and execute `connectedDebugAndroidTest`, not just compile APKs.
- Persistence test distinguishes ordinary cold start from explicit open and uses persisted storage across lifecycle recreation.
- `AGENTS.md` stays concise and does not contradict `docs/design-system.md` or product docs.

## Tasks

### [x] Task 1 — UI-token source regression gate

**Files:** Create `app/src/test/java/com/yg/moduread/UiTokenUsageTest.kt`, `app/src/test/resources/ui-token-baseline.txt`. Read UI Kotlin sources only.

**Interface:** Scan for raw numeric `dp`/`sp`, literal `Color(0x...)`, and literal opacity arguments. Exclude only `Design.kt` and `Theme.kt`. Baseline occurrences are keyed by relative path, rule, and literal, retaining duplicates. Current occurrences must be a subset of the baseline multiset, so debt can shrink but not grow. Runs with existing `:app:testDebugUnitTest` and needs no Gradle/workflow edit.

**Steps:** Inventory/sort existing matches; implement scanner/test; prove a new occurrence is rejected using a fixture or temporary edit restored immediately; run focused JVM test if possible. Report exact test command/result.

**Done when:** New uses and new UI files are checked; violations report path/rule/value; existing or fewer uses pass.

### [x] Task 2 — API 34 instrumentation CI

**Files:** Modify `.github/workflows/android.yml` and `.github/workflows/release.yml` only.

**Interface:** Add emulator-backed `:app:connectedDebugAndroidTest --no-daemon` on API 34, preserving unit tests, release assembly, artifact/publish steps.

**Steps:** Add/adjust only workflow setup and emulator test step; validate YAML and confirm task/API names match this repo. Do not edit app/test sources.

**Done when:** Both build/PR and tagged-release workflows run tests on API 34 and fail on test failure.

### [x] Task 3 — Reader startup/persistence integration test

**Files:** Create `app/src/androidTest/java/com/yg/moduread/ReaderPersistenceInstrumentedTest.kt` only. Read existing Activity/root/ViewModel/stores/tests.

**Interface:** Use real Android context and app `SharedPreferences`. Seed stale transient session metadata, a recent record, and nonzero per-document progress; launch without external URI; verify Home-first behavior and retained recent/progress; explicitly resume/open and verify saved position. Use isolated fixture data and always clean it up. If full UI resume is infeasible, cover actual store plus activity behavior separately in this file and report the limitation rather than editing production code.

**Steps:** Implement setup/cleanup; cover normal launch and persisted values; cover explicit resume and lifecycle/ViewModel recreation. Do not run Gradle until integration verification.

**Done when:** Instrumentation guards Home-first launch and persistent recents/position across recreation.

### [x] Task 4 — Canonical design and decision guidance

**Files:** Modify `docs/design-system.md`; create root `AGENTS.md` only.

**Interface:** Keep `docs/design-system.md` the sole durable UI spec. Document token-change process and that baseline additions are not acceptable in lieu of migrating raw values. Root guidance routes UI work to that spec and durable product decisions to roadmap/acceptance docs.

**Steps:** Add a concise verification/change-control section naming tokens and JVM guard; add concise contributor routing; cross-check for contradictory policy.

**Done when:** A new contributor can find the canonical UI spec, product decision docs, and validation process.

## [x] Integration Verification (orchestrator only)

Review file boundaries and preserve unrelated edits; run `git diff --check`; then run `:app:testDebugUnitTest`, app/test APK compilation, and API 34 `:app:connectedDebugAndroidTest` once after all changes are integrated. Report only completed checks and any environment limitation.
