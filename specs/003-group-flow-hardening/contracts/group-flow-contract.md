# Group Flow Contract

This contract describes behavior at the existing app/repository boundary. It introduces no public API or `GroupRepository` signature changes.

## Expense submission

- The ViewModel accepts at most one expense submission while that form is saving; later submit intents during that interval do not call the repository.
- A failed save keeps the draft available and permits another submission.
- The repository accepts a draft only when the target group exists and is writable and the payer, every share participant, and every item assignee have active membership in that same group.
- On invalid membership or a failed write, the expense, splits, items, and timeline event are all absent.

## Settlement submission

- The ViewModel accepts at most one settlement submission while its confirmation is saving.
- A failed save keeps the confirmation available for retry.
- Both settlement parties must have a membership row in the target group. A former member may settle a prior balance.
- On invalid membership or a failed write, neither the settlement nor its timeline event is inserted.

## Safe Revert

- An ordinary storage exception ends progress, leaves the confirmation available, and exposes a retryable error.
- Cancellation propagates to the caller.
- Only a successful revert emits success messaging or haptic feedback.

## Expense composer accessibility

- TalkBack can distinguish the amount field and each percentage/fixed amount field by purpose and member.
- A changed split validation error is announced politely and is not announced redundantly when the feedback has not changed.
- Visible layout and existing visual styling are unchanged by this accessibility-only work.

## Shared summary

- Hub and detail presentation use one result and therefore report matching remaining debt and completion ratios for the same group snapshot.
- The calculation excludes reverted financial records, treats zero outstanding debt as fully settled, and does not mutate persisted ledger data.
