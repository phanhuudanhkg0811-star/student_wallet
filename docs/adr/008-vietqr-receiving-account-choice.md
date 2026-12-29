# ADR-008: Confirm the receiving account for new VietQR requests

- **Status**: Accepted & Implemented (2026-12-29 — implemented in `:feature:scanner` with `ReceivingAccountResolver`, `DebtViewModel` QR-01..QR-08 resolution & stale-choice invalidation, accessible `ReceivingAccountConfirmationDialog`, 10-locale strings, and unit tests)
- **Date**: 2026-12-28
- **Related**: [ADR-005: Unified VietQR bank profile and F22 handoff](005-unified-vietqr-bank-profile-and-f22-handoff.md), Plan 083

## 1. Context & Problem

Settings mirrors the bank profile to the device on sign-in and on save, and the local profile survives logout. F22 (the scanner's VietQR request feature) stores its receiving account separately. It offers the profile during account setup, uses the saved scanner account when creating requests, and renders each existing QR from the request's embedded account snapshot.

A different scanner account may be stale or deliberately reserved for expenses such as shared housing. The student should be able to tell where a new payment will go and make that choice offline. Existing requests must keep their original destination, as required by ADR-005.

## 2. Options

| Option | Benefit | Tradeoff |
| --- | --- | --- |
| Keep separate accounts | Preserves intentional scanner defaults and adds no interruption. | A student who changes Settings can still generate a request to the old account without noticing. |
| Always follow the profile when available | Makes Settings the default destination across features. | Silently changes where new requests go, including for students who set up a dedicated scanner account. |
| Prompt only when valid destinations differ | Makes the destination an explicit choice while preserving the scanner default. | Adds a decision to each mismatched creation until the student explicitly changes the saved account; requires localized copy and stale-choice handling. |

## 3. Recommendation

Compare the current on-device Settings profile and saved scanner account when the student submits a new request. A destination is a validated bank BIN and account number. Use the validated values after supported input normalization, compare account numbers as strings, and preserve leading zeroes. Display labels and holder names do not determine destination equality. Validate holder names separately according to the account form; differences between valid names alone do not trigger a destination prompt. When the destinations match, use the saved scanner account, including its holder name.

For two different valid destinations, show the bank name and masked account number with the final digits for each, labeled **Scanner account** and **Settings account**. Ask the student to choose, with neither option preselected, then confirm or cancel. Choosing either account for this creation does not change a default. Offer an explicit **Replace saved scanner account** action for the Settings account, with the persistence consequence stated before confirmation. Save the replacement only on successful creation, together with the new requests; cancel keeps the draft and writes nothing. The Settings profile is never written by this flow. The choice is reversible for future requests through scanner account editing.

| | English | Tiếng Việt |
| --- | --- | --- |
| Title | Which account should receive this payment? | Bạn muốn nhận tiền vào tài khoản nào? |
| Options (synthetic) | Scanner account — Sample Bank A ••••0042; Settings account — Sample Bank B ••••0789 | Tài khoản trong trình quét — Ngân hàng mẫu A ••••0042; Tài khoản trong Cài đặt — Ngân hàng mẫu B ••••0789 |
| Actions | Use for this request only · Replace saved scanner account · Cancel | Chỉ dùng cho yêu cầu này · Thay tài khoản đã lưu trong trình quét · Hủy |

Read both accounts locally; do not require sign-in or connectivity. Keep manual entry available when neither account is usable, and keep explicit scanner setup available when only the profile is usable. Label account source, bank and final digits for TalkBack without exposing the full account number. Do not distinguish choices by color alone; keep the confirmation and cancel actions reachable with large text and return focus to the draft on cancel. Budget for all ten display locales, including translated masking and action patterns, long-label layout, and screen-reader review.

## 4. Decision matrix

The table describes valid accounts unless noted. Confirmation means an extra destination decision beyond the normal request submission or explicit account setup.

| Case | State or action | Destination | Persistence | Confirmation |
| --- | --- | --- | --- | --- |
| QR-01 | Neither account is usable | No code until the student enters and validates an account manually. | Save the scanner account only through explicit setup, and snapshot it on creation. | No mismatch prompt; manual setup required. |
| QR-02 | Only the Settings profile is usable | Use the Settings profile, identified in the request review, or let the student go to manual scanner setup before submitting. | Snapshot the destination on creation; using the profile does not populate the scanner default. | No mismatch prompt. |
| QR-03 | Only the scanner account is usable | Use the scanner account. | Snapshot it on creation; leave both defaults as they were. | No mismatch prompt. |
| QR-04 | Both accounts have the same validated BIN and number | Use the saved scanner account even if the holder names differ. | Snapshot it on creation; leave both defaults as they were. | No mismatch prompt. |
| QR-05 | Both accounts are usable and destinations differ | Use the account the student confirms. | Snapshot the selection. Replace the scanner default only with explicit approval and successful creation. | Required. |
| QR-06 | A destination changes while the form or confirmation is open | Resolve against current accounts on submission. If the reviewed destination pair changes while confirmation is open, discard the choice and show the refreshed review; never silently submit to a different destination. | No writes from stale confirmation. Snapshot the destination only after fresh submission. | Required if the refreshed pair still differs; otherwise require a fresh normal submission. |
| QR-07 | Offline with a mismatch; student cancels | Both local options remain available; cancel produces no code and returns to the draft. | No requests or default changes on cancel. | Required to proceed with either destination. |
| QR-08 | Open or share an existing request | Use its embedded receiving-account snapshot. | No account or request snapshot writes. | No mismatch prompt. |

A batch uses one reviewed destination for every new request. Make the batch size clear when confirming a mismatch; “use once” covers that batch only. A repeat or reissue that creates new requests follows the same flow, including creation from a prefilled handoff. Opening or resharing an existing request uses its existing snapshot. Bind approval to the active draft and reviewed account values; recheck them before writing and discard the approval when the draft is canceled or replaced.

Treat a blank or malformed account as unavailable and never encode it. If the other account is valid, show it in review and identify which saved details need attention; never repair or overwrite invalid data automatically. If the local lookup is still pending or fails, distinguish that from an absent profile: retain the draft and allow retry or deliberate manual setup instead of silently proceeding as if the profile were absent.

## 5. Validation and open questions

**Paper walkthrough (synthetic, masked fixtures).** Start with a saved scanner account at Sample Bank A `••••0042` and a Settings account at Sample Bank B `••••0789`. Submit a two-person batch offline. Choose Settings once: both new requests should have the Settings destination and the scanner default should still end in `0042`. Repeat with explicit replacement: the new requests and scanner default should now use the Settings destination, while an earlier request still ends in `0042`. Walk through cancel and a Settings change while confirmation is open; neither should write anything before the student makes a fresh choice. Use a same-destination fixture with differing holder names and a synthetic account number beginning with zeroes to check the equality rules.

**Future implementation checks.**

- In `DebtViewModelTest`, extend the coverage around `editingTheAccountKeepsExistingRequestsUnchanged` and `theProfileOffersItsAccount`. Exercise QR-01 through QR-08, including a late lookup or account update in a superseded form, invalid data, cancellation, use-once versus replacement, and batch/reissue behavior. Assert request counts, chosen snapshots, and default persistence.
- Decode generated VietQR payloads and assert the exact bank BIN and account number (including leading zeroes) for each selected destination and every batch item. Compare an existing request's payload before and after a profile change and scanner-account replacement. On an offline device or emulator, reopen and reshare that earlier request and verify its decoded code is unchanged; also check TalkBack and large text in the confirmation dialog.
- Run `node scripts/check-locale-parity.mjs` and `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug :app:assembleRelease --no-daemon`.

**Measured baseline and hypotheses.** The existing scanner ViewModel characterization and the security/core unit-test tasks returned success before this proposal. The walkthrough and future checks above describe expected outcomes. Whether students notice the mismatch, understand use-once versus replacement, and find recurring prompts acceptable remains unmeasured.

**Open questions.** ADR-005 leaves open whether to seed an empty Settings profile from a legacy scanner account. This proposal keeps that case on the scanner account and does not decide a migration. Require maintainer approval before any migration, automatic replacement, or new persistent preference. Revisit this proposal if F22 changes how it snapshots request accounts.
