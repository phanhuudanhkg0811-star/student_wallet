# Thư mục `core/data/`

Chứa phần lưu trữ offline dùng chung cho toàn app:

- Room Database (`AppDatabase` v3 + `AutoMigration(1 -> 2)` cho Budget/Savings + `MIGRATION_2_3` không phá hủy dữ liệu cá nhân, thêm các bảng Group `N-N`: `groups`, `members`, `group_members`, `group_expenses`, `group_expense_splits`, `group_expense_items`, `group_settlements`, `group_activity_events`)
- DAO & Repository triển khai (`BudgetDao`, `TransactionDao`, `CategoryDao`, `GroupDao`, `RoomBudgetRepository`, `OfflineTransactionRepository`, `OfflineGroupRepository`, `RoomBankTransactionWriter`)
- `DataStoreSettingsRepository` (Preferences DataStore cho tiền tệ, theme, dynamic color)
- Bộ ghi báo cáo và xuất dữ liệu (`PdfReportWriter`, `XlsxReportWriter`, `CsvReportWriter`, `AndroidReportExporter`)

Không nằm ở đây: chỉ mục tìm kiếm Room FTS4 trong bộ nhớ (thuộc `:feature:transaction`), backup/restore AES-256 (thuộc `:feature:security`), WorkManager định kỳ (thuộc `:feature:transaction`).
