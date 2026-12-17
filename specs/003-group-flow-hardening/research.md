# Research: Group Flow Hardening

## Decisions

### Guard repeated submissions in the ViewModel

- **Decision**: Check each form's current saving state before starting its expense or settlement write. Keep the form and reset saving state after ordinary failures so the user can retry.
- **Rationale**: UI controls can be disabled, but repeated intents can arrive independently of button state. The ViewModel is the existing intent boundary and the spec requires one write during an in-progress save.
- **Alternatives considered**: UI-only disabling does not guard repeated intents. Repository-level deduplication would require idempotency keys or interface changes outside this scope.
- **Verification focus**: Suspend the fake repository, send repeated intents, assert one repository call, then inject a failure and retry.

### Validate membership atomically in the persistence adapter

- **Decision**: In the existing Room transactions, validate all referenced IDs against memberships for the target group before inserting any expense, split, item, settlement, or timeline rows. Require `ACTIVE` membership for a new expense payer, every split participant, and every item assignee; allow `ACTIVE` or `FORMER` membership for settlement parties.
- **Rationale**: Foreign keys prove that a member exists globally but do not prove membership in a particular group. Keeping this invariant in `OfflineGroupRepository` protects all callers, and transaction rollback prevents partial data.
- **Alternatives considered**: ViewModel-only validation can be bypassed by other repository callers. Separate non-transactional checks could race membership changes and leave partial data.
- **Verification focus**: Exercise two groups with distinct members, invalid payer/split/item/settlement references, former-member settlement, former-member expense rejection, and zero inserted rows after rejection.

### Keep Safe Revert errors recoverable and cancellation structured

- **Decision**: Catch ordinary repository exceptions in the Safe Revert interaction, clear its progress state, retain the confirmation for retry, and show a retryable error. Rethrow `CancellationException`; emit haptic or success messaging only for a successful result.
- **Rationale**: A thrown storage error currently leaves the dialog marked in progress. Cancellation is control flow and must not be reported as success or an ordinary failure.
- **Alternatives considered**: Closing the confirmation on failure removes the retry path. Swallowing cancellation violates structured coroutine behavior.
- **Verification focus**: Test a repository exception, retry success, and cancellation propagation.

### Add accessibility semantics without changing composer layout

- **Decision**: Give the amount entry and each member percentage/fixed amount field a meaningful accessible name that includes field purpose and member. Expose changed split validation as a polite live announcement, avoiding redundant announcements for unchanged feedback.
- **Rationale**: The fields and error are visually understandable but can be ambiguous to TalkBack. Preserve native text-field semantics to avoid duplicating labels already supplied by visible labels.
- **Alternatives considered**: A broad visual redesign is outside the five-item scope and is unnecessary to expose these semantics.
- **Verification focus**: Navigate with TalkBack and long member names; confirm focus order, distinct field purpose, and non-interruptive error updates.

### Share a pure balance summary calculation

- **Decision**: Add a pure group-domain calculation that accepts a group detail snapshot and returns shared balance values used by hub and detail presentation. Preserve the existing policy: remaining debt is the sum of positive net balances; completion is `1` when total outstanding owed volume is zero, otherwise clamp `1 - remainingDebt / totalOutstandingOwedVolume` to `[0, 1]`. Reverted expenses and settlements are excluded by the existing balance optimizer.
- **Rationale**: The existing call sites duplicate the same arithmetic. One result prevents policy drift and can be independently tested without UI state.
- **Alternatives considered**: Keeping calculations in each ViewModel call site retains duplication. Moving feature-specific summary types into `:core` violates module ownership; keep this calculator in `:feature:group`.
- **Verification focus**: Active and archived snapshots, reverted records, partial settlements, zero-debt and fully settled cases; assert hub and detail consume matching values.

## Repository findings

- `GroupViewModel.submitExpense()` and `submitSettlement()` set `isSaving` but do not guard against repeated intents.
- `OfflineGroupRepository.recordExpense()` and `recordSettlement()` already use Room transactions; they check group existence and archive state but not group membership. The DAO can query memberships scoped to a group.
- Safe Revert transaction methods allow storage exceptions to propagate, while `GroupViewModel.confirmSafeRevert()` currently lacks recovery handling.
- `AddGroupExpenseSheet.kt` contains an unlabeled custom amount field, percentage/fixed fields without member-specific labels, and validation text without a live announcement.
- `summarizeGroup()` and `applyDataBundle()` duplicate remaining-debt and completion-ratio calculations.
- Existing test homes are `GroupViewModelTest.kt`, `GroupDatabaseMigrationTest.kt`, and the group domain unit-test package.

## Dependencies and unresolved decisions

- No new library, service, schema, or `GroupRepository` signature is needed.
- Stitch MCP tools and resources were not available in this session. This scope has no visual redesign or layout change; if implementation requires one, revisit the project's visual-design gate before that work.
