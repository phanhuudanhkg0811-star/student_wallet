# Module `:core`

Module dùng chung duy nhất cho toàn bộ 6 module trong `feature/`.

## Cấu trúc bên trong `src/main/java/com/example/student_wallet/core/`

- `data/` — Room Database (`AppDatabase` v3 với `AutoMigration(1 -> 2)` cho Budget/Savings và `MIGRATION_2_3` cho Group `N-N`), Entity, DAO (`BudgetDao`, `TransactionDao`, `CategoryDao`, `GroupDao`), Repository (`RoomBudgetRepository`, `OfflineTransactionRepository`, `OfflineGroupRepository`, `RoomBankTransactionWriter`), `DataStoreSettingsRepository` (Preferences DataStore) và bộ ghi báo cáo (`PdfReportWriter`, `XlsxReportWriter`, `CsvReportWriter`, `AndroidReportExporter`). FTS4 là chỉ mục trong bộ nhớ nằm ở `:feature:transaction`; Backup AES-256 nằm ở `:feature:security`.
- `domain/` — Model dùng chung (`Transaction`, `Category`, `Budget`, `GroupModels`, `WalletSettings`, `CurrencyOption`, `AmountPolicy` với `MAX_AMOUNT = 999_000_000L` và `sanitizeDigits` / `parseNonNegative` / `parsePositive`...), Formatters (`MoneyFormatter.format`, `formatSigned`, `formatNonBreaking`, `formatSignedNonBreaking`), Interface Repository (`TransactionRepository`, `TransactionEditor`, `BudgetRepository`, `GroupRepository`, `SettingsRepository`, `BankTransactionWriter`, `ReceiptLinks`), thanh toán QR EMVCo/VietQR (`domain/payment/`), `ReportExporter`.
- `ui/` — Material 3 Theme (`Student_walletTheme`, `FinanceColors`), màu sắc, Typography (`tnum`), Motion (`WalletMotion`) và component dùng chung (`MoneyText` với non-breaking space & tabular numerals, `ThousandsGroupingVisualTransformation`, `BudgetProgressBar`, `FinoraCard`...).
