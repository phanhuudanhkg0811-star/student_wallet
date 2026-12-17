# Module `:core`

Module dùng chung duy nhất cho toàn bộ 5 module trong `feature/`.

## Cấu trúc bên trong `src/main/java/com/example/student_wallet/core/`

- `data/` — Room Database (`AppDatabase` v3 với `AutoMigration(1 -> 2)` cho Budget/Savings và `MIGRATION_2_3` cho Group `N-N`), Entity, DAO (`BudgetDao`, `TransactionDao`, `CategoryDao`, `GroupDao`), Repository (`RoomBudgetRepository`, `OfflineGroupRepository`), DataStore, Backup AES-256.
- `domain/` — Model dùng chung (`Transaction`, `Category`, `Budget`, `GroupModels`, `AmountPolicy` với `MAX_AMOUNT = 999_000_000L` và `sanitizeDigits` / `parseNonNegative` / `parsePositive`...), Formatters (`MoneyFormatter.format`, `formatSigned`, `formatNonBreaking`, `formatSignedNonBreaking`), Interface Repository (`TransactionRepository`, `GroupRepository`, `SettingsRepository`) & Thuật toán / Export (`ReportExporter`).
- `ui/` — Material 3 Theme (`Student_walletTheme`), màu sắc, Typography (`tnum`), Motion (`WalletMotion`) và Component dùng chung (`MoneyText` với non-breaking space & tabular numerals, `ThousandsGroupingVisualTransformation`...).
