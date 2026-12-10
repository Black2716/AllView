# Retro Guardrails Specification

**Date:** 2026-12-10

## Context

The product-polish pass added Home-first cold start, recent-file resume copy, accessibility tests, format guidance, and acceptance documentation. The retrospective found that several quality promises still depend on human review or local-only validation.

## Approved improvements

1. **UI-token regression gate:** run a JVM source audit under existing `testDebugUnitTest` CI. Since the UI already contains raw values, use an occurrence-sensitive checked-in baseline: current uses may stay or decrease, but additions fail. Do not add new per-file exemptions; only `Design.kt` and `Theme.kt` define tokens.
2. **Instrumentation CI:** compile and run `connectedDebugAndroidTest` on an API 34 emulator in Android build and tagged release workflows.
3. **Reader persistence coverage:** add an Android integration test proving normal cold launch stays on Home while recents and per-document position persist for explicit resume. Exercise real app preferences/context, not only a pure policy function.
4. **Durable design/process source:** keep `docs/design-system.md` as the single long-lived UI specification. Explain how approved visual-token changes are made and verified; add concise root `AGENTS.md` routing contributors to design and product decision docs.

## Constraints

- Preserve all pre-existing uncommitted product/UI work; do not reset, stash, overwrite, add dependencies, or change product behavior.
- Implementation write sets are exclusive. Do not run Gradle concurrently; the orchestrator runs shared verification after integrating results.
- Do not commit.

## Acceptance

- New raw UI token bypasses fail `testDebugUnitTest`; existing baseline violations cannot increase.
- Both workflows execute instrumentation tests on API 34 and fail on test failures.
- A real Android test covers Home-first launch and persisted recent/progress data.
- UI spec and repository contribution guidance agree on one source of truth and update process.
