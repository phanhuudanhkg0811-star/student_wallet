# Implementation Plan: Group Flow Hardening

**Branch**: `003-group-flow-hardening` | **Date**: 2026-12-16 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/003-group-flow-hardening/spec.md`

## Summary

Harden the existing offline group flows against repeated writes and invalid group-member references, keep Safe Revert retryable after storage failures, make expense split fields and validation feedback understandable with TalkBack, and calculate group debt/completion summaries through one pure domain policy. Keep changes in the existing `:feature:group` and `:core` seams, retain Room transaction atomicity, and make no schema or repository-interface changes.

## Technical Context

**Language/Version**: Kotlin 2.2.10; Android native app with Jetpack Compose and Material Design 3

**Primary Dependencies**: Room 2.8.5, kotlinx.coroutines 1.11.0, Android Lifecycle ViewModel, Compose BOM 2026.02.01; existing dependencies only

**Storage**: Existing local Room `AppDatabase`; group writes remain inside existing database transactions. No schema migration.

**Testing**: `:feature:group` JVM unit tests, `:core` JVM tests where applicable, Room instrumented repository tests, and manual TalkBack navigation of the expense composer

**Target Platform**: Android, minSdk 26, compileSdk/targetSdk 37

**Project Type**: Offline-first native mobile app with Clean Architecture, MVI-style ViewModel state/effects, and seven Gradle modules

**Performance Goals**: Membership validation adds bounded local reads within the existing write transaction; summary calculation remains in-memory over the current group snapshot. No new latency target is specified.

**Constraints**: Feature modules depend only on `:core`; preserve exact integer VND arithmetic, atomic rollback, existing repository contracts, and database schema. New expenses require active members; settlements may include former members of that group. Keep the composer layout unchanged; UI scope is accessibility semantics and announcement behavior.

**Scale/Scope**: Five upgrades in `IDEAS.md`, limited to group ViewModel flows, group persistence validation, expense composer accessibility, and a shared group-domain summary. No server scale requirements.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

- **PASS — Native/offline architecture**: Uses the existing Kotlin, Compose, Room, and local-first architecture; no external service or cross-feature dependency is added.
- **PASS — Module boundaries**: Feature logic and the pure calculator remain in `:feature:group`; persistence membership checks remain in `:core` at `OfflineGroupRepository`/`GroupDao`. No `:core` contract change is planned.
- **PASS — Financial integrity and privacy**: Validate every referenced member against the target group before inserting any row, inside the existing transaction. Preserve exact monetary values and prevent partial financial or timeline writes.
- **PASS — Recoverability and coroutine behavior**: Retry state remains after ordinary write failures; Safe Revert clears progress on failure and rethrows coroutine cancellation. Success feedback is emitted only after success.
- **PASS — Test discipline**: Add deterministic ViewModel and domain unit tests plus Room-backed integration coverage for membership and rollback invariants.
- **REVIEWED — UI/design workflow**: The Stitch project/design system and the required frontend, Android mobile, and Compose skills have been reviewed; see `quickstart.md` for references, Light/Dark contrast measurements, touch-target inspection, and device test evidence. Existing light-banner contrast shortfalls are recorded for follow-up while the requested composer styling is preserved. TalkBack announcement verification is tracked explicitly by T019.
- **PASS — Scope and schema**: No schema migration, external interface, personal transaction flow, or other feature screen changes.

## Project Structure

### Documentation (this feature)

```text
specs/003-group-flow-hardening/
├── plan.md              # This file (/speckit.plan command output)
├── research.md          # Phase 0 output (/speckit.plan command)
├── data-model.md        # Phase 1 output (/speckit.plan command)
├── quickstart.md        # Phase 1 output (/speckit.plan command)
├── contracts/           # Phase 1 output (/speckit.plan command)
└── tasks.md             # Phase 2 output (/speckit.tasks command - NOT created by /speckit.plan)
```

### Source Code (repository root)
```text
core/src/main/java/com/example/student_wallet/core/
├── data/local/dao/GroupDao.kt
├── data/repository/OfflineGroupRepository.kt
└── domain/model/GroupModels.kt

core/src/androidTest/java/com/example/student_wallet/core/data/repository/
└── GroupDatabaseMigrationTest.kt

feature/group/src/main/java/com/example/student_wallet/feature/group/
├── GroupViewModel.kt
├── domain/                         # pure shared balance summary calculation
└── ui/AddGroupExpenseSheet.kt

feature/group/src/test/java/com/example/student_wallet/feature/group/
├── GroupViewModelTest.kt
└── domain/                         # focused balance summary tests
```

**Structure Decision**: Preserve the existing seven-module layout and repository seam. The ViewModel owns duplicate-submit and Safe Revert UI state; `OfflineGroupRepository` enforces membership invariants within Room transactions; a pure calculation under `feature/group/domain` owns shared summary policy; the existing Compose expense sheet owns accessible semantics. No public `GroupRepository` signature changes are required.

**Post-design Constitution Check**: Core architecture, module ownership, financial transactionality, public contracts, and the documented US3 UI Design-to-Code review PASS. The remaining release checks are manual TalkBack speech-event verification (T019) and CI on the completed feature SHA after it is safely published (T021).

## Complexity Tracking

No architectural complexity violations identified; US3 remains blocked by the constitution gate above.
