# ADR 009: Assistant allowance after recurring bills

- **Status**: Accepted & Implemented
- **Date**: 2026-12-28
- **Scope**: `:app`, `:core`, `:feature:assistant`, and Budget forecast parity

## 1. Context & Problem

The assistant's daily allowance uses the allocated limits and posted expenses from a plan covering today. Budget also shows how much is available per day after reserving money for unposted recurring commitments. A student asking whether they can afford something after rent needs that second figure; the existing allowance alone can make more money look available before the rent posts.

[ADR 003](003-recurring-budget-cashflow-forecast.md) preserves the posted-only allowance and defines the recurring forecast. This proposal keeps both meanings intact. The two figures should describe the same plan and inputs, including while an occurrence moves from the recurring schedule into the ledger.

## 2. Options

| Option | Benefit | Trade-off |
| --- | --- | --- |
| Link to Budget only | Keeps the current answer and adds no forecast wording. | A student explicitly asking about rent still needs to open Budget and find the right period. |
| Show both figures when the student explicitly asks about bills | Answers the question in chat while keeping ordinary allowance replies short. | The local parser must recognize supported ways of asking about bills in each display language. |
| Automatically show both figures whenever there are pending commitments | Surfaces the lower amount even if the student does not think to ask about bills. | Lengthens everyday replies and puts two similar-looking numbers in front of students who asked for one. |

## 3. Recommendation

Show both figures for an explicit after-bills allowance question about today. Keep the current reply for a plain allowance question. The adjusted figure comes first, with a label that says it accounts for all unposted recurring bills in the period. A question mentioning rent qualifies, but does not narrow the calculation to rent alone. Keep the existing Open Budget action when the host supports it.

**Host contract.** Retain the nullable `AssistantHost.dailySafe` callback and its existing `DailySafe` result. Add a separate optional callback, defaulting to `null`, for an after-bills allowance snapshot. The snapshot carries the plan key and dates, as-of date and zone, the existing `DailySafe`, and a commitment result: a calculated forecast (including a verified zero in-period total) or unavailable. A missing covering plan or a sum of allocated limits at or below zero produces no snapshot; because `null` does not distinguish the causes, use neutral wording such as “I don't have a usable budget for today” when neither callback supplies a base figure. If the new callback is absent or its forecast is unavailable, preserve the base figure when available and explain the missing forecast. Ordinary allowance requests continue to use the existing callback.

`:app` wires the optional capability. Use the existing `BudgetEngine.summary` and the `:core` `RecurringCommitmentObserver` and `CashflowForecastCalculator` for the calculation. Share the forecast inputs and calculator output with Budget through `:core`; the assistant only recognizes the request and presents the result. Feature modules continue to depend only on `:core` and do not import one another. The calculation and request routing stay on-device.

**Commitment availability.** Today `RecurringCommitmentAdapter` catches flow errors and emits `emptyList()`, and `RecurringCommitmentObserver.Empty` can stand in for a missing adapter and also emit an empty list. Neither emission proves there are no commitments. The future shared read-only contract must distinguish a successful read (including an empty list), an unavailable or failed read, and a missing adapter. Only a successful, coherent read can establish a zero in-period total. Until the contract can make that distinction, suppress the forecast and retain the base-only fallback.

**Plan and date.** Use one saved plan covering today, retaining the existing first-covering-plan selection rule and the sum of that plan's allocated limits. Capture the device time zone and as-of date once per answer. Count non-deleted expenses dated from the plan start through the lesser of that date and the plan end, interpreting timestamps in that zone. Use the same posted spend for both calculations and for today's spend if it is shown. Use the engines' inclusive day count and existing whole-unit integer division after flooring negative spendable amounts to zero. The engines return zero sentinels for an explicitly evaluated closed period; neither is a daily figure to display. The live today-only host never selects a closed period and uses the same no-snapshot fallback when no plan covers today. Name the plan's date range in the answer when one is available. Budget can stay on the period the user selected; if that differs, the Budget link opens Budget as usual and the answer tells the user which period to select to compare figures.

**Posting consistency.** Derive both figures from one coherent snapshot of the selected plan, allocations, ledger, and recurring occurrences. Count an overdue unposted occurrence if its due date is still within the plan; do not pull in overdue items from before the plan starts. When a bill posts, the same occurrence must leave commitments as its transaction enters counted expenses. Room can commit before the recurring store advances `nextDueMonth`, so reading the two flows independently does not guarantee this. A shared snapshot reader should validate that inputs stayed stable across the read and reconcile any in-flight occurrence against its corresponding committed ledger row using the recurring posting journal. Do not match by amount, category, or due date alone. If a consistent result cannot be established, show the base figure alone and mark the forecast unavailable. The existing read-only observer remains the source of recurring commitments; the implementation must establish how to expose enough posting state for this guarantee.

**Answer examples (April 11–30):**

- **English:** “For April 11–30, you have ₫100,000 per day after setting aside ₫3,000,000 for recurring bills. Based on recorded spending alone, your daily allowance is ₫250,000.”
- **Tiếng Việt:** “Từ 11 đến 30 tháng 4, bạn có thể chi 100.000 ₫ mỗi ngày sau khi dành 3.000.000 ₫ cho các khoản định kỳ. Nếu chỉ tính các khoản chi đã ghi nhận, mức chi mỗi ngày là 250.000 ₫.”

Use localized date and currency formatting, complete translatable sentences, and resource-backed wording across all ten display languages. Validate explicit bill questions in all ten locales, including ordinary queries that must retain the existing response. Keep the adjusted figure first in screen-reader order, speak both labels and their per-day units, and use words to convey unavailable and overcommitted states. Neither color nor visual placement alone should distinguish the two figures.

## 4. Worked cases

Amounts are in VND; the last two columns are per day. Unless stated otherwise, the plan is April 11–30, the as-of date is April 11, the allocated limit is 6,000,000, and there are 20 days left. CF-01 and CF-02 compare snapshots at the same as-of date so that posting is the only change.

| Case | Inputs and expected handling | Base | After recurring bills |
| --- | --- | ---: | ---: |
| CF-01 | Rent of 3,000,000 is due April 11 and still unposted; posted spend is 1,000,000. | 250,000 | 100,000 |
| CF-02 | The same rent posts on April 11. Posted spend becomes 4,000,000; that occurrence leaves commitments and pending now totals 0. | 100,000 | 100,000 (equal; state there are no unposted bills in this period instead of repeating the figure) |
| CF-03 | A successful commitment read confirms no in-period commitments; posted spend is 1,000,000. | 250,000 | 250,000 (equal; state there are no unposted bills in this period) |
| CF-04 | No saved plan covers April 11. The live host returns no snapshot and uses neutral no-usable-budget wording. | Unavailable | Unavailable |
| CF-05 | Engine boundary: explicitly evaluate April 11–30 on May 1. With no newer plan, the live today-only host has no covering plan and uses the CF-04 fallback. | 0 engine sentinel; no daily figure | 0 engine sentinel; no daily figure |
| CF-06 | Posted spend is 1,000,000 and pending commitments total 5,500,000; projected spending exceeds the limit by 500,000. | 250,000 | 0 (say recurring bills exceed the available budget) |
| CF-07 | The commitment adapter is missing (including an `Empty` stand-in), or the read is unavailable or fails; posted spend is 1,000,000. | 250,000 | Unavailable: cannot verify recurring bills |
| CF-08 | As of April 12, rent of 3,000,000 due April 11 is overdue and remains unposted; posted spend is 1,000,000 and 19 days remain. | 263,157 | 105,263 |

## 5. Validation and open questions

- **Future core and app host tests:** Turn CF-01–CF-08 into tests at the relevant calculator, shared snapshot, and host boundaries. Test CF-04 at host selection (no covering plan) and CF-05 at the engine boundary (explicitly supplied closed period, zero days and two zero sentinels); a live host test on May 1 should assert the same no-snapshot result as CF-04. Separately test a covering plan without positive allocation. At the shared snapshot boundary, assert that a successful empty read yields verified zero (CF-03), while a failed read and a missing adapter each yield unavailable (CF-07), even when the legacy observer emits an empty list for those cases. Cover in-period overdue versus before-period overdue, local midnight, and whole-unit rounding. Test posting before the ledger commit, after commit but before schedule advance, and after advance. A read during posting must account for rent once or return forecast unavailable; also cover a rolled-back write and subsequent retry.
- **Future assistant host and answer engine tests:** Extend `HostFlowTest` for explicit and ordinary requests, absent or failing forecast capability, verified empty commitments, an overcommitted plan, and the optional Budget button. If posted spending already includes a purchase made today, today's spend is context only; never subtract it again from either daily amount. Assert neutral no-usable-budget wording for a null result, with no daily figures. Say “There are no unposted recurring bills in this period” only after a successful read establishes zero; for a failed read or a missing adapter, say “I couldn't verify recurring bills. Your daily allowance based on recorded spending is …” Omit the daily amount if the base is also unavailable. Preserve cancellation and the existing overspent and missing-budget behavior for ordinary requests.
- **Future Budget parity check:** With the same plan, date, zone, and stable snapshot, verify that the base amount equals Budget's posted-only daily allowance, and that the commitment total, adjusted amount, and overcommitted state agree with Budget's forecast. Select a different period in Budget and verify that the assistant still names the covering period and explains which period to select for comparison. Verify that the phased posting cases do not show a doubled deduction on either surface.
- **Future implementation gates:** `node scripts/check-locale-parity.mjs` and `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug :app:assembleRelease --no-daemon`.

Maintainers should approve the local intent wording for bill-specific questions in all ten languages, the read-only posting state needed to guarantee a coherent snapshot, and whether the existing Budget action should later gain a plan-specific destination. If Budget changes how it selects plans, computes date cutoffs, or receives worker posting updates, recheck the worked cases before implementation.
