# ADR 003: Recurring Commitments & Budget Cashflow Forecast

- **Status**: Accepted & Implemented (Plan `041`)
- **Date**: 2026-12-26
- **Scope**: `:core`, `:feature:transaction`, `:feature:budget`, `:feature:assistant`

## 1. Context & Problem

Students configure fixed monthly bills (rent, utilities, internet, subscriptions) through `:feature:transaction`'s Recurring Expenses feature (`MonthlyExpense` and `ExpenseSchedule` in `feature/transaction/.../recurring/MonthlyExpense.kt`). However, `:feature:budget`'s `BudgetEngine.summary()` calculates `BudgetSummary.remaining` and `BudgetSummary.dailySafe` strictly from already-posted `Spending` records (`!it.date.isAfter(today)`).

Early in a budget period — before a scheduled expense like rent posts on the 25th — `BudgetSummary.dailySafe` overstates discretionary daily spending power by the full unposted bill amount.

At the same time, StudentWallet enforces strict module isolation: feature modules depend only on `:core` and never cross-import each other. `RecurringStore` and its DataStore delegate (`internal val Context.expenseSchedules by preferencesDataStore("monthly_expenses")`) are currently `internal` to `:feature:transaction`, so neither `:feature:budget` nor `:feature:assistant` can read upcoming commitments directly.

## 2. Decision — Module Boundary via `:core` Read-Only Contract

We introduce a read-only domain contract in `:core` (`com.example.student_wallet.core.domain.budget`) rather than moving `RecurringStore` or introducing cross-feature dependencies:

- **`RecurringCommitment`**: Immutable `:core` domain model representing an active recurring monthly commitment (`id`, `name`, `amount`, `dayOfMonth`, `categoryId`, `nextDueMonth`).
- **`RecurringCommitmentObserver`**: Read-only `:core` interface:
  ```kotlin
  interface RecurringCommitmentObserver {
      fun observeCommitments(): Flow<List<RecurringCommitment>>
  }
  ```
- **Ownership & DI wiring**:
  - `:feature:transaction` retains sole ownership of creating, deleting, and posting recurring expenses via `RecurringStore` and `RecurringWorker`.
  - In Koin, `:feature:transaction` binds an implementation of `RecurringCommitmentObserver` backed by its `RecurringStore` (or a `:core`-hosted read adapter over the same `"monthly_expenses"` DataStore) — achieving **zero cross-feature imports** and **zero Room/DataStore data migration**.
  - **Single DataStore instance rule**: Whichever module hosts the read path must NOT register a second `preferencesDataStore("monthly_expenses")` delegate in the same process, because Android DataStore throws `IllegalStateException` if two `DataStore` instances open the same file concurrently. Either inject the single DataStore instance via Koin or keep the single `preferencesDataStore` owner in `:core`.

## 3. Forecast Math & Avoiding Double-Counting

`ExpenseSchedule` stores `month: YearMonth` as the **next unposted** month (`advance()` increments `month` immediately after `RecurringStore.postDue` inserts the transaction into Room). Because `nextDueMonth` advances on posting:

1. **No double-counting**: Enumerating occurrences for a commitment starting at `nextDueMonth` through `YearMonth.from(periodEnd)` naturally excludes occurrences that have already been posted to Room and reflected in `spentSoFar`.
2. **In-period and overdue unposted items**: Any enumerated occurrence whose `dueDate` falls inside `[periodStart .. periodEnd]` is included when `daysLeft > 0`. This covers both upcoming bills in `[max(today, periodStart) .. periodEnd]` and overdue unposted items in `[periodStart .. today)` that `RecurringWorker` has not yet flushed.
3. **Date clamping parity**: `RecurringCommitment.dateIn(month)` preserves `MonthlyExpense.dateIn(month)`'s exact clamping rule:
   ```kotlin
   month.atDay(minOf(dayOfMonth, month.lengthOfMonth()))
   ```
4. **Explicit dual-figure presentation**: Keep existing `BudgetSummary.remaining` and `BudgetSummary.dailySafe` intact so historical spending calculations do not change unexpectedly, and surface two explicit forecast metrics from `CashflowForecastCalculator`:
   - `committedUpcoming`: sum of unposted recurring occurrences due inside the active period.
   - `discretionaryDailySafe = ((limit - spentSoFar - committedUpcoming).coerceAtLeast(0)) / daysLeft`.
   - Plus per-category projected totals (`projectedSpentByCategory = spentByCategory + committedByCategory`, using `CashflowForecast.committedByCategory`) so `:feature:budget` can flag categories projected to exceed 100% before period end.

## 4. Edge Cases

- **Multi-month custom `BudgetPeriod`**: Iterating `month` from `nextDueMonth` through `YearMonth.from(periodEnd)` handles multi-month periods naturally — a single monthly commitment can emit multiple `ScheduledOccurrence` entries within one custom period.
- **Leap years & 31st-of-month clamping**: Clamping `minOf(dayOfMonth, month.lengthOfMonth())` on each `YearMonth` independently ensures `dayOfMonth = 31` resolves to `2026-02-28` in non-leap February, `2028-02-29` in leap February, and `2026-03-31` in March without carrying day drift forward.
- **Periods entirely in the past**: When `today > periodEnd` (`daysLeft == 0`), the forecast treats the period as closed: `upcomingOccurrences` is empty, `committedUpcoming = 0`, and `discretionaryDailySafe = 0`.
- **Overflow safety**: VND monetary amounts use 64-bit `Long` arithmetic and input policies bound individual entries to `AmountPolicy.MAX_AMOUNT` (`999_000_000L`), preventing overflow across realistic commitment counts.

## 5. Secondary Consumer Synergy

`:feature:assistant`'s `FinancialInsightEngine` (specifically `FinancialInsightEngine.allowance(...)`) can also inject `RecurringCommitmentObserver` and call `CashflowForecastCalculator.compute(...)` to answer conversational queries such as *"Hôm nay mình còn được tiêu bao nhiêu sau tiền trọ?"* with consistent numbers matching `:feature:budget`.

## 6. Follow-up Implementation Plan Outline

1. Add `RecurringCommitmentObserver` to `:core` and bind the single-DataStore-backed implementation from `:feature:transaction` (or shared `:core` DataStore provider) in Koin.
2. Inject `RecurringCommitmentObserver` into `BudgetViewModel` and combine commitments with current `BudgetPeriod` spending via `CashflowForecastCalculator.compute(...)`.
3. Add a *"Đã cam kết định kỳ"* forecast card in `BudgetScreen` displaying `committedUpcoming`, `discretionaryDailySafe`, upcoming scheduled occurrences, and category over-allocation warnings, with localized strings across all 10 supported `AppLanguage` locales.
4. Optionally wire `RecurringCommitmentObserver` into `FinancialInsightEngine.allowance(...)` in `:feature:assistant`.
