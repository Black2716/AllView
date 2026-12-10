# AllView Product Polish Implementation Plan

> **For agentic workers:** Execute tasks in parallel only within the disjoint file scopes below. Preserve pre-existing working-tree changes. Do not commit.

**Goal:** Make AllView's local-document open/read/resume promise clearer and more verifiable without broadening it into an editor or file manager.

**Architecture:** Keep persisted per-document reading positions intact while making cold start Home-first and improving the recent-home explanation and first-launch scroll fallback. Publish format boundaries and a task-based acceptance checklist as separate documents. Add accurate legacy-Office recovery copy plus Compose instrumentation contracts. The orchestrator alone updates the roadmap/README and runs shared Gradle verification after integration.

**Tech Stack:** Kotlin, Jetpack Compose, existing Compose UI test/JUnit4 dependencies, Markdown.

**Spec:** `docs/product-roadmap.md`

## Global Constraints

- Preserve the local-first contract: no account, ads, or routine network dependency.
- Preserve the read-only reader scope; do not add formats or new product features in this pass.
- Preserve all pre-existing uncommitted UI/design changes; no reset, stash, or overwrite.
- Keep subtask write scopes disjoint; no parallel Gradle invocation and no commits.
- Do not claim automated or device validation unless the orchestrator's verification completes.

## Review Focus

- Tapping a recent item continues using the already saved per-document position.
- First-launch open-file action remains reachable with short viewport or large system font scale.
- Reader toolbar accessibility descriptions and touch bounds meet the existing 48dp contract.
- Format support documentation does not promise capabilities unsupported by parser code.
- Manual/device-only flows are clearly separated from automated test claims.

## Tasks

- [ ] **T1 — Format compatibility matrix** (`docs/format-support-matrix.md` only). Inspect current parser registry/adapters; list supported formats, format-dependent tools, and unsupported legacy binary formats with user-facing limitations and source references.
- [ ] **T2 — Recent-home affordance and responsive reachability** (`HomeScreen.kt` and new `HomeScreenProductTest.kt` only). Explain that recent items reopen at the saved position, avoid numerical progress claims, and enable scrolling when the viewport is short or font scale exceeds 1.2. Test the displayed copy and callback behavior.
- [ ] **T3 — Home-first cold start** (`ReaderViewModel.kt` and new `StartupOpenPolicyTest.kt` only). On a normal cold start show home/recents instead of force-opening persisted sessions; preserve explicit external-open precedence and per-document progress.
- [ ] **T4 — Reader toolbar accessibility contract** (new `ReaderChromeAccessibilityTest.kt` only). Use the existing Compose test stack to assert toolbar semantics for directory, search, font size, and more, and minimum 48dp bounds.
- [ ] **T5 — Product acceptance checklist** (`docs/product-acceptance.md` only). Document local picker/external open/resume/recovery/navigation/accessibility tasks and separate automated from manual validation.
- [ ] **T6 — Product roadmap and navigation** (`docs/product-roadmap.md`, `README.md` only). Persist the agreed product direction, phased priorities, success measures, and links to the matrix/checklist.
- [ ] **T7 — Legacy Office recovery guidance** (`DocParserRegistry.kt`, `DocRepository.kt`, and new `LegacyOfficeHintsTest.kt` only). Ensure `.doc`, `.ppt`, and `.xls` unsupported messages recommend the matching modern format and unknown formats receive neutral guidance.
- [ ] **T8 — Integration verification** (no additional feature edits unless a verification failure requires a scoped fix). Run unit tests and debug app/test APK compilation once, inspect the final diff, and report any environment limitation.

## Execution Notes

T1–T5 and T7 have independent write sets and are dispatched concurrently. T6 is performed by the orchestrator while agents work; it references stable document names. T8 starts only after all parallel edits are returned and reviewed.
