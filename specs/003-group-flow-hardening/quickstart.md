# Quickstart: Group Flow Hardening

## Prerequisites

- Android SDK and the repository's configured JDK/Gradle toolchain.
- An Android emulator or connected device for Room instrumented tests.
- A device or emulator with TalkBack enabled for the composer accessibility check.

## Automated validation

From the repository root, run the group and core JVM tests:

```bash
./gradlew :feature:group:testDebugUnitTest :core:testDebugUnitTest
```

Run the database-backed repository tests on a connected device or emulator:

```bash
./gradlew :core:connectedDebugAndroidTest
```

Run the repository's full local quality gate:

```bash
./gradlew testDebugUnitTest assembleDebug
```

Expected results:

- Repeated expense and settlement intents while a fake write is paused produce one repository call; failed writes can be retried.
- Invalid cross-group and former-member expense references are rejected before any ledger or timeline row is written.
- Former members can settle existing balances; invalid settlement parties leave no settlement or timeline row.
- A Safe Revert exception restores retryable confirmation state with no success effect; a successful retry produces one revert. Cancellation propagates.
- Domain summary cases agree for active and archived groups, reverted expenses, partial settlements, and fully settled groups.

## TalkBack verification

1. Install and open the app on an Android device/emulator, then enable TalkBack in Android accessibility settings.
2. Open a group and launch the expense composer.
3. Move TalkBack focus through the custom total amount and the percentage and fixed split modes. Swipe within the composer as needed to reach the member fields.
4. Confirm each field announces its purpose and associated member; repeat with long member names.
5. Enter values that make a split invalid, then correct them. Confirm the changed error is announced politely and unchanged feedback does not interrupt every edit.
6. Confirm visible labels do not result in duplicate speech and the composer remains usable.

To verify the queued speech on an emulator, open **TalkBack settings → Developer settings → Log output level**, select **VERBOSE**, and accept the confirmation. Clear logcat before the walkthrough, then inspect TalkBack's speech entries:

```bash
adb logcat -c
adb logcat -v raw | grep 'Speaking fragment text='
```

On Windows, use `findstr /C:"Speaking fragment text="` instead of `grep`. Each entry includes the queued utterance and its triggering accessibility event; capture logs only with test data because verbose logs can include spoken content.

## Related design details

- [Data model](data-model.md)
- [Group flow contract](contracts/group-flow-contract.md)

## Expense composer accessibility/design review

- **Design source:** Stitch project `13682498333170319805` (`StudentWallet`), its existing percentage/accessibility screen [`04236c8d2f9c4acdaa189b10c828681c`](https://stitch.withgoogle.com/projects/13682498333170319805); review both percentage and fixed-split concepts against the existing composer rather than redesigning the sheet. The Stitch design system calls for a calm, single-column, scrollable Android Material 3 expense composer, the emerald finance palette, explicit field labels and member identities, and controls with at least 48 dp targets.
- **Code/design references reviewed:** `core/src/main/java/com/example/student_wallet/core/ui/theme/Color.kt`, `FinanceColors.kt`, and the two existing prototypes under `docs/design/`. Reviewed the design with the `design-taste-frontend`, `mobile-design`, and `android-jetpack-compose-expert` skill guidance. Keep the sheet layout and styling unchanged; announce validation after a short input quiet period and expose the settled text through the existing banner semantics.
- **Contrast findings:** checked with WCAG relative-luminance foreground/background ratios using the current theme tokens and the banner's 12% tint. Primary body text is 16.89:1 light / 15.10:1 dark; error banner text is 4.26:1 light / 6.24:1 dark. Existing income-green ready-banner text is 3.75:1 on its light tinted banner (<4.5:1 for normal text), versus 7.10:1 dark. The warning is documented; visual colors were not changed because this task expressly preserves the existing composer style.
- **Automated accessibility evidence:** `GroupExpenseAccessibilityTest.validationStaysPoliteAcrossChangedErrorsAndCorrection` runs on the API 37 emulator and verifies the polite live region across 50,000-to-40,000 VND discrepancy updates, an unrelated title edit with unchanged validation, correction to a valid split, and a long member-specific field label. Validation speech is sent after a 500 ms quiet period so rapid keystrokes produce one settled announcement.
- **TalkBack device evidence:** Enabled TalkBack's verbose output on the API 37 emulator, entered a 10,000 VND fixed share for a long-named member, and captured `Speaking fragment text="Còn thiếu 40000 đ. Đang lệch: 40.000 đ"` with `TYPE_ANNOUNCEMENT`. The first 50,000 VND discrepancy was announced once. After an unrelated title edit, no duplicate validation utterance appeared; only the title's `TYPE_VIEW_TEXT_CHANGED` was spoken. This verifies the changed discrepancy and unchanged feedback behavior under the numeric keyboard. The 500 ms quiet period is intentional so keystroke announcements do not interrupt the settled discrepancy.

## Convergence validation and release gate

Executed successfully on the API 37 emulator and local Gradle toolchain:

```text
./gradlew testDebugUnitTest assembleDebug
./gradlew :core:connectedDebugAndroidTest
./gradlew :app:connectedDebugAndroidTest
./gradlew testDebugUnitTest assembleDebug :core:connectedDebugAndroidTest :app:connectedDebugAndroidTest
git diff --check
```

The core connected XML report contains both `GroupDatabaseMigrationTest` tests (including cross-group membership/rollback and former-member settlement); the app connected XML report contains both `ExampleInstrumentedTest` and `GroupExpenseAccessibilityTest`, with zero failures. The core Android test runner was added to `core/build.gradle.kts`; previously the nominal core instrumented Gradle task succeeded without executing tests because the AndroidX test runner dependency was missing.

The repository has an open PR for a different feature (`feat/transaction-create-similar`, PR 27). Its successful CI run 49593109052 is for SHA `38301a18f7213c8a825e343c2095ce8856480d56` only; it does **not** validate this feature. Do not push this mixed, uncommitted workspace to that PR or mark CI green for this changeset. T021 requires publishing the isolated, completed feature commit to an appropriate `main`/`dev`-targeting PR or branch and verifying the resulting Android CI run.
