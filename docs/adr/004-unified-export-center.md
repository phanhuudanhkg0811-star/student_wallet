# ADR 004: Unified Export & Backup Center

- **Status**: Proposed (Direction Spike D4 — `2026-12-26`)
- **Related**: Plan `018` (export writer hardening), Plan `028` (`BudgetReportBuilder` spike)

## 1. Context & Problem

StudentWallet already shares a single reporting engine in `:core` (`ReportDocument`, `ReportExporter`, `AndroidReportExporter`, `CsvReportWriter`, `XlsxReportWriter`, and `PdfReportWriter`), supporting `PDF`, `XLSX`, and `CSV` outputs with KPI cards, horizontal bar charts, and multi-table sections. However, export and backup entry points are fragmented across modules:

- **Personal Ledger export** lives inside Settings (`:feature:security`) via `PersonalReportBuilder`.
- **Group Settlement export** lives inside each group's overflow sheet (`:feature:group`) via `GroupExportSheet` and `GroupSettlementReportBuilder`.
- **Encrypted `.wallet` backup** lives in a separate Settings card (`:feature:security`) backed by `WalletBackupCoordinator`.
- **Budget & Savings plans** have **no report builder or export flow at all**.
- **Save/Share boilerplate is duplicated** across modules (`SecurityViewModel.exportToStream` / `SecurityViewModel.requestShareExport` vs `GroupViewModel.triggerExportReport`).

Without a unifying architecture, adding Budget & Savings export would duplicate picker/share wiring a third time and make it harder for users to discover all backup and export options in one place.

## 2. Decision — `:core`-Centric Export Catalog

All data needed to build Personal, Budget & Savings, and Offline Group reports already lives behind `:core` repositories (`TransactionRepository`, `BudgetRepository`, `SavingGoalRepository`, `GroupRepository`, `SettingsRepository`) and `:core`'s `ReportExporter`.

We will standardize on a `:core`-centric export catalog without breaking feature-module isolation:

1. **Define a unified `ExportSource` sealed model in `:core`** representing every exportable dataset:
   - `PersonalLedger(period)`
   - `BudgetAndSavings(periodKey)`
   - `GroupSettlement(groupId)`
   - `EncryptedWalletBackup` (delegated to `WalletBackupCoordinator` in `:feature:security`)
2. **Host one dedicated Export & Backup Center page inside Settings (`:feature:security`)** containing all four sources:
   - Format selector: `PDF` / `XLSX` / `CSV` for tabular reports, `.wallet` AES-256-GCM v2 for encrypted backups.
   - Consistent Save-to-device (`CreateDocument`) and Share (`FileProvider`) actions using a single shared helper/coordinator path.
   - Optional deep-links from `BudgetScreen`, `GroupDetailScreen`, and `TransactionScreen` into the relevant source section.
3. **Prove extensibility with `BudgetReportBuilder` in `:core`**:
   - This spike adds pure-Kotlin `com.example.student_wallet.core.domain.export.BudgetReportBuilder` directly in `:core`, consuming `BudgetPlan`, `BudgetLimit`, `WalletSavingGoal`, `Transaction`, and `CurrencyOption` and producing a `ReportDocument` compatible with all existing writers.

## 3. Consistency & Security Guardrails

- **Formula-injection hardening**: All CSV and XLSX exports must flow through `:core`'s hardened `CsvReportWriter` and `XlsxReportWriter` (Plan `018`).
- **Safe share cache & filenames**: All `FileProvider` shares write to `cacheDir/exports/` via `AndroidReportExporter.exportToCacheFile` using sanitized, filesystem-safe prefixes from each builder's `suggestedFileNamePrefix(...)` (no `/` or platform-invalid characters). `AndroidReportExporter` prunes cached exports older than 24 hours (`EXPORT_CACHE_TTL_MILLIS`).
- **App-lock enforcement**: Respect `isAppLocked` overlay rules whenever launching SAF pickers or system Share sheets, matching existing `SecurityScreen` behavior.

## 4. Localization & Formatting

- Report builders remain pure Kotlin with zero Android dependencies so unit tests execute fast on the JVM.
- Builders accept an explicit labels container (exemplified by `BudgetReportLabels`), defaulting to Vietnamese strings for pure-JVM compatibility.
- Android UI callers pass localized `stringResource(...)` values covering all 10 supported `AppLanguage` locales (`vi`, `en`, `ja`, `ko`, `zh-CN`, `th`, `fr`, `de`, `es`, `pt`).
- Currency values are formatted consistently through `MoneyFormatter`.

## 5. What Stays In-Place

- Keep `GroupExportSheet` inside `GroupDetailScreen` as a fast contextual shortcut pointing at the same `GroupSettlementReportBuilder` and `ReportExporter`.
- Centralizing management in Settings must **not** regress quick, in-context group settlement sharing.

## 6. Follow-up Implementation Plan Outline

1. Move/share `PersonalReportBuilder` and `GroupSettlementReportBuilder` into `:core` (or expose thin `:core` builder facades alongside `BudgetReportBuilder`).
2. Add the `ExportSource` sealed model in `:core/domain/export`.
3. Add `ExportCenterPage` inside `:feature:security` hosting all four sources with unified Save/Share actions and `isAppLocked` gating.
4. Wire an "Export" toolbar action on `BudgetScreen` (and optional deep-links from `TransactionScreen` / `GroupDetailScreen`) routing to the Export & Backup Center.
5. Add 10-language localized string resources for `BudgetReportLabels` and the Export & Backup Center UI.
