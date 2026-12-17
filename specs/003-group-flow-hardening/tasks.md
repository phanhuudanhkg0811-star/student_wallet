# Tasks: Group Flow Hardening

**Input**: Design documents from `specs/003-group-flow-hardening/`

**Prerequisites**: `plan.md`, `spec.md`, `research.md`, `data-model.md`, `contracts/group-flow-contract.md`, and `quickstart.md`

**Tests**: Included because `IDEAS.md` specifies verification for every upgrade and the constitution requires deterministic coverage for financial rules, repository invariants, and ViewModel state flows.

**Organization**: Tasks are grouped by the four user stories in `spec.md` and preserve the priority order. Test tasks precede their implementations.

## Phase 1: Setup

**Purpose**: Project setup is already complete. Kotlin, Gradle, Room, Compose, and the required test modules exist; no dependency or project initialization task is needed.

## Phase 2: Foundational

**Purpose**: No feature-wide infrastructure blocks the stories. Each story uses an existing module seam; no schema migration or shared API change is required.

---

## Phase 3: User Story 1 - Reliable Group Expense and Settlement Writes (Priority: P1) — MVP

**Goal**: Prevent repeated submissions and reject expense or settlement references outside the target group's membership, with whole-write rollback and retry after failure.

**Independent Test**: Pause fake expense and settlement writes and submit twice; verify one call each and successful retry after failure. Use two groups with distinct memberships to verify cross-group expense/settlement rejection, zero partial rows, active-member expense rules, and former-member settlement support.

### Tests for User Story 1

- [X] T001 [P] [US1] Add paused-write duplicate-submit and failure-retry tests for expense and settlement intents in `feature/group/src/test/java/com/example/student_wallet/feature/group/GroupViewModelTest.kt`.
- [X] T002 [P] [US1] Add Room-backed cases for cross-group payer, split participant, item assignee, and settlement parties; verify zero financial/activity rows on rejection, former-member expense rejection, and former-member settlement success in `core/src/androidTest/java/com/example/student_wallet/core/data/repository/GroupDatabaseMigrationTest.kt`.

### Implementation for User Story 1

- [X] T003 [US1] Add a group-scoped batch membership lookup in `core/src/main/java/com/example/student_wallet/core/data/local/dao/GroupDao.kt`, resolving the canonical constraints for `GroupMemberCrossRef.groupId`, `GroupMemberCrossRef.memberId`, and `GroupMemberCrossRef.status` from `specs/003-group-flow-hardening/data-model.md`.
- [X] T004 [US1] Validate every expense payer, split participant, and item assignee as an active member, and both settlement parties as members (active or former), before the first insert inside each existing Room transaction in `core/src/main/java/com/example/student_wallet/core/data/repository/OfflineGroupRepository.kt`; apply `GroupMemberCrossRef.groupId`, `GroupMemberCrossRef.memberId`, and `GroupMemberCrossRef.status` constraints from `specs/003-group-flow-hardening/data-model.md`.
- [X] T005 [P] [US1] Guard `submitExpense()` and `submitSettlement()` against a second intent while the matching form is saving in `feature/group/src/main/java/com/example/student_wallet/feature/group/GroupViewModel.kt`; preserve the existing form retry behavior after a failed write.

**Checkpoint**: Repeated submissions create one write; all membership and atomic rollback cases pass; failed writes remain retryable.

---

## Phase 4: User Story 2 - Recoverable Safe Revert (Priority: P2)

**Goal**: Keep Safe Revert confirmation retryable after storage exceptions, preserve coroutine cancellation, and emit success feedback only after success.

**Independent Test**: Make Safe Revert throw and verify progress resets, confirmation remains available with an error, and no success effect occurs. Retry successfully and verify one revert. Verify cancellation propagates.

### Tests for User Story 2

- [X] T006 [US2] Add Safe Revert exception/retry and cancellation-propagation tests in `feature/group/src/test/java/com/example/student_wallet/feature/group/GroupViewModelTest.kt`.

### Implementation for User Story 2

- [X] T007 [US2] Add retryable error state to `SafeRevertConfirmState` in `feature/group/src/main/java/com/example/student_wallet/feature/group/GroupContract.kt`.
- [X] T008 [US2] Handle ordinary Safe Revert exceptions by clearing progress and preserving confirmation, rethrow `CancellationException`, and keep success effects inside the successful-result branch in `feature/group/src/main/java/com/example/student_wallet/feature/group/GroupViewModel.kt`.
- [X] T009 [P] [US2] Display the retryable Safe Revert error while keeping the confirmation action available in `feature/group/src/main/java/com/example/student_wallet/feature/group/ui/GroupTimelineSection.kt`.

**Checkpoint**: Storage failure restores a retryable confirmation without success feedback; cancellation remains cancellation; retry success records one revert.

---

## Phase 5: User Story 3 - Accessible Expense Split Entry (Priority: P2)

**Goal**: Make the custom amount and member split fields distinguishable with TalkBack and announce changed validation politely without altering the composer layout.

**Independent Test**: Follow the TalkBack steps in `specs/003-group-flow-hardening/quickstart.md` with long member names, using amount, percentage, and fixed split fields and changing an invalid split.

### Implementation and verification for User Story 3

- [X] T010 [US3] Complete the UI Design-to-Code gate for the expense composer: inspect `core/ui` tokens and `docs/design/`, create/review the concept with Stitch MCP and `design-taste-frontend`, `mobile-design`, and `android-jetpack-compose-expert`, and verify applicable Light/Dark contrast and touch-target requirements before modifying `feature/group/src/main/java/com/example/student_wallet/feature/group/ui/AddGroupExpenseSheet.kt`.
- [X] T011 [US3] Add a meaningful accessible name to the custom total amount field and member-specific names to percentage/fixed fields, and expose changed split validation feedback as a polite live announcement in `feature/group/src/main/java/com/example/student_wallet/feature/group/ui/AddGroupExpenseSheet.kt`; preserve existing visible labels and layout.
- [X] T012 [US3] Run the manual TalkBack steps in `specs/003-group-flow-hardening/quickstart.md`, confirming field purpose/member speech, long-name handling, polite changed-error announcements, and no redundant announcements.

**Checkpoint**: TalkBack can identify each specified field and hear relevant validation changes without repeated interruption.

---

## Phase 6: User Story 4 - Consistent Group Balance Summaries (Priority: P3)

**Goal**: Use one pure financial summary policy for hub and detail debt totals and completion ratios across active/archived groups, reverted expenses, partial settlements, and fully settled groups.

**Independent Test**: Verify calculator results for each specified financial case and confirm hub and detail expose matching remaining debt and completion values for the same snapshot.

### Tests for User Story 4

- [X] T013 [P] [US4] Add pure summary cases for active and archived groups, reverted expenses, partial settlements, zero debt, and fully settled groups in `feature/group/src/test/java/com/example/student_wallet/feature/group/domain/GroupBalanceSummaryCalculatorTest.kt`.
- [X] T014 [P] [US4] Add a ViewModel regression case asserting hub and selected-group detail report matching totals and completion ratios for the same snapshot in `feature/group/src/test/java/com/example/student_wallet/feature/group/GroupViewModelTest.kt`.

### Implementation for User Story 4

- [X] T015 [US4] Implement a pure group summary calculation returning member balances, active spend/count, remaining debt, completion ratio, and current-user net from a group snapshot in `feature/group/src/main/java/com/example/student_wallet/feature/group/domain/GroupBalanceSummaryCalculator.kt`.
- [X] T016 [US4] Replace duplicated summary arithmetic in `summarizeGroup()` and `applyDataBundle()` with the shared calculation in `feature/group/src/main/java/com/example/student_wallet/feature/group/GroupViewModel.kt`, preserving existing hub/detail presentation types.

**Checkpoint**: Calculator unit cases pass and the hub/detail integration test reports matching summary values.

---

## Phase 7: Polish & Cross-Cutting Concerns

**Purpose**: Run the feature and repository quality gates after all stories are integrated.

- [X] T017 Run the full local validation commands in `specs/003-group-flow-hardening/quickstart.md`, including `./gradlew testDebugUnitTest assembleDebug`, then confirm Android CI in `.github/workflows/ci.yml` is green before merge; resolve any regressions in the owning story files. The original workspace's full local Gradle, Room, and app accessibility suites pass. GitHub Actions passed the complete repository unit-test and debug-APK workflow. A separate Windows rerun on the isolated current-`dev` worktree hit four unrelated assistant DataStore temp-file rename IO failures; the Linux CI run passed.

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: Already satisfied; no setup tasks.
- **Foundational (Phase 2)**: No blocking infrastructure tasks; existing module boundaries, Room transactions, and test targets are in place.
- **User stories (Phases 3–6)**: Behavior is independently testable after the existing project setup. Prioritize US1 first for the MVP. US2 and US3 do not depend on US1 behavior; US4 does not depend on US1–US3 behavior.
- **Polish (Phase 7)**: Depends on all desired stories being complete.

### User Story Dependencies and File Coordination

- **US1 (P1)**: Independent; delivers the MVP.
- **US2 (P2)**: Behavior is independent. Its ViewModel test edits share `GroupViewModelTest.kt` with US1, so serialize edits to that file or coordinate them.
- **US3 (P2)**: Independent after its UI Design-to-Code gate; touches the composer UI and quickstart verification steps.
- **US4 (P3)**: Behavior is independent. Its ViewModel regression test also touches `GroupViewModelTest.kt`, so schedule that edit after US1/US2 test edits or coordinate it.

### Within Each User Story

- Write requested tests before implementation tasks.
- For US1, complete T003 before T004; T005 is independent of the repository changes after T001 is ready.
- For US2, complete T007 before T008 and T009; T008 and T009 can proceed in parallel.
- For US3, complete T010 before T011 and T012.
- For US4, write T013 and T014 before implementation; complete T015 before T016.

### Parallel Opportunities

- **US1**: T001 and T002 can run in parallel. After the tests are written, T005 can run alongside T003/T004 once T003 is complete; T004 depends on T003.
- **US2**: After T007, T008 and T009 touch different files and can run in parallel.
- **US3**: Complete T010 before changing the UI in T011; run T012 on a TalkBack device afterward.
- **US4**: T013 and T014 can be authored in parallel. After both tests are in place, complete T015, then T016; T016 depends on T015 and T014.
- **Across stories**: After T010 completes, US3 can proceed alongside another story. Coordinate or serialize changes to shared `GroupViewModelTest.kt` across US1, US2, and US4.

## Parallel Examples

### User Story 1

```text
Task: T001 in feature/group/src/test/java/com/example/student_wallet/feature/group/GroupViewModelTest.kt
Task: T002 in core/src/androidTest/java/com/example/student_wallet/core/data/repository/GroupDatabaseMigrationTest.kt
```

### User Story 2

```text
After T007:
Task: T008 in feature/group/src/main/java/com/example/student_wallet/feature/group/GroupViewModel.kt
Task: T009 in feature/group/src/main/java/com/example/student_wallet/feature/group/ui/GroupTimelineSection.kt
```

### User Story 4

```text
Task: T013 in feature/group/src/test/java/com/example/student_wallet/feature/group/domain/GroupBalanceSummaryCalculatorTest.kt
Task: T014 in feature/group/src/test/java/com/example/student_wallet/feature/group/GroupViewModelTest.kt
```

## Implementation Strategy

### MVP First

1. Complete User Story 1 tasks T001–T005.
2. Run the focused `:feature:group` unit tests and `:core:connectedDebugAndroidTest` scenarios described in `specs/003-group-flow-hardening/quickstart.md`.
3. Confirm duplicate protection, retry, membership rules, and atomic rollback before proceeding.

### Incremental Delivery

1. Land US1 as the financial-integrity MVP.
2. Add US2 Safe Revert recovery and validate independently.
3. Add US3 TalkBack semantics and perform device verification.
4. Add US4 shared summary calculation and matching hub/detail checks.
5. Complete T017 for the full required local and CI quality gates.

## Phase 8: Convergence

- [X] T018 Review the existing expense-composer designs and design system in Stitch project `13682498333170319805` (including the percentage/accessibility and fixed-split concepts) against `:core` theme tokens, `docs/design/`, and the `design-taste-frontend`, `mobile-design`, and `android-jetpack-compose-expert` guidance. Preserve the existing scrollable single-column Material 3 layout; verify source-defined 48 dp actions and Light/Dark semantic colors. Findings are documented in `quickstart.md`.
- [X] T019 Announce the settled expense validation politely and suppress repeats after unrelated edits. Verify 50,000→40,000 VND with a long fixed-split member name on TalkBack, then change an unrelated title and confirm no duplicate discrepancy utterance. The emulator's TalkBack verbose log recorded one `TYPE_ANNOUNCEMENT` for each changed validation and none for the unchanged title edit; the Compose semantics regression test also passes.
- [X] T020 Extend Safe Revert failure and cancellation tests to collect ViewModel effects and assert that no success message or haptic is emitted per FR-009 and Constitution VI. Failure asserts no success effects, retry asserts one success message and haptic, and cancellation asserts no success effects.
- [X] T021 Run Android CI against the completed feature changeset after it is pushed to a CI-triggering ref, and record the green result before merge per T017 and Constitution VI. Workflow dispatch [49746216504](https://github.com/phanhuudanhkg0811-star/student_wallet/actions/runs/49746216504) passed on `codex/003-group-flow-hardening`, commit `cd02684041a5707b169569d96115990a0bb4e960`; unit tests, debug APK build, and artifact upload all succeeded.

## Phase 9: Convergence

- [X] T022 Reconcile the post-design and complexity status in `specs/003-group-flow-hardening/plan.md` with completed TalkBack verification and green CI per plan: Post-design Constitution Check / Complexity Tracking (contradicts).
- [X] T023 Remove the duplicate `androidx.compose.ui.semantics.liveRegion` import from `feature/group/src/main/java/com/example/student_wallet/feature/group/ui/AddGroupExpenseSheet.kt` per plan: composer implementation scope (unrequested).

## Phase 10: Convergence

- [X] T024 Review and justify the Kotlin/JVM ignore patterns in `.gitignore` (`/out/`, `*.class`, `*.jar`, `*.log`, `.env*`) and universal temporary/OS patterns (`Thumbs.db`, `*.tmp`, `*.swp`): they match the mandatory Kotlin/git setup verification guidance for this Android repository and do not alter feature behavior.

## Phase 11: Convergence

- [X] T025 CRITICAL Declare the existing `androidx.test:runner:1.7.0` dependency and version in `gradle/libs.versions.toml` and replace the hardcoded `androidTestImplementation` coordinate in `core/build.gradle.kts` with its catalog alias; preserve the instrumented test runner and verify the core connected tests still execute per Constitution: Technical & Design System Standards, Verified Toolchain & SDK Baseline (contradicts). `:core:connectedDebugAndroidTest` passed and executed both `GroupDatabaseMigrationTest` cases.
- [X] T026 Complete the TalkBack field-label verification beyond the recorded fixed-field case: focus the custom total amount field and each percentage field with multiple members and long names, confirm distinct spoken purpose/member labels without duplicate speech, and record expected and observed results in `specs/003-group-flow-hardening/quickstart.md`; correct field semantics in `feature/group/src/main/java/com/example/student_wallet/feature/group/ui/AddGroupExpenseSheet.kt` only if verification fails per T012, US3/AC1, US3/AC2, and SC-004 (partial). The API 37 emulator announced `Editing. Edit box. Tổng số tiền khoản chi. 0`, then distinct announcements for `Phần trăm phải trả của Alexandria long named member` and `Phần trăm phải trả của A longer named member too`, each with `TYPE_VIEW_ACCESSIBILITY_FOCUSED`; no duplicate field-label utterances were observed. The app accessibility instrumented test also passed for all three labels.
