# Data Model: Group Flow Hardening

This feature adds no persisted entities or database columns. It tightens invariants over existing records and introduces a derived, in-memory summary result.

## Existing persisted records and validation

### Group membership (`GroupMemberCrossRef`)

| Field | Meaning | Constraint for new expenses | Constraint for settlements |
|---|---|---|---|
| `GroupMemberCrossRef.groupId` | Group that owns the membership | Must equal expense target group | Must equal settlement target group |
| `GroupMemberCrossRef.memberId` | Existing member identity | Every referenced ID must have an `ACTIVE` membership in the target group | Both parties must have a membership in the target group |
| `GroupMemberCrossRef.status` | Membership lifecycle (`ACTIVE`, `FORMER`) | Must be `ACTIVE` | `ACTIVE` and `FORMER` are accepted |

The expense reference set includes its payer, all split participants, and every item assignee. A person who exists in another group but has no membership row in the target group is invalid. Validate the full set before inserting any expense-related row.

### Group expense ledger bundle

An expense write may create one expense, zero or more splits, zero or more items, and one activity event. These records are one atomic unit: any validation or persistence failure leaves none of them newly inserted.

### Group settlement ledger bundle

A settlement connects a payer (`fromMemberId`) and recipient (`toMemberId`) under one `groupId`, and may create one activity event. Both endpoints must have membership in that group. Former membership is valid for settling old balances. Invalid references leave neither settlement nor activity event.

## ViewModel-only lifecycle state

### Expense and settlement submission

| State | Meaning | Allowed next state |
|---|---|---|
| Ready | Form is editable and not saving | Saving, or Ready after local validation error |
| Saving | A write is in progress; repeated submit intents are ignored | Completed on success; Ready with recoverable error on ordinary failure |
| Completed | One ledger write succeeded and the form closes | New form flow |

### Safe Revert confirmation

| State | Meaning | Allowed next state |
|---|---|---|
| Confirmable | Confirmation dialog is available | Reverting, dismissed |
| Reverting | Revert request is in progress | Completed, or Confirmable with error after ordinary failure |
| Completed | Repository confirms the revert; success effect may be emitted | Dialog/detail closes |

Coroutine cancellation propagates; it is not treated as a completed or ordinary failed revert.

## Derived Group Financial Summary

The pure calculation consumes an existing group detail snapshot (group metadata, expenses, settlements, and member state) and exposes values needed by hub and selected-group detail:

- member balance summaries;
- active expense count and total active spend;
- remaining unsettled debt, computed as the sum of positive member net balances;
- settlement completion ratio, computed as `1` when total outstanding owed volume is zero, otherwise `clamp(1 - remainingUnsettledDebt / totalOutstandingOwedVolume, 0, 1)`;
- current-user net balance when a member is marked as the current user, otherwise zero.

Reverted expenses and settlements do not affect active financial balances. Archived groups use the same calculation policy as active groups; archiving does not rewrite ledger history.
