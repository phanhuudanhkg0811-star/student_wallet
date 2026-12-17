# Thư mục `core/data/`

Chứa phần lưu trữ offline dùng chung cho toàn app:
- Room Database (`AppDatabase` v3 + `AutoMigration(1 -> 2)` cho Budget/Savings + `MIGRATION_2_3` không phá hủy dữ liệu cá nhân, FTS4, bảng Group `N-N`: `groups`, `members`, `group_members`, `group_expenses`, `group_expense_splits`, `group_expense_items`, `group_settlements`, `group_activity_events`)
- DAO & Repository triển khai (`BudgetDao`, `TransactionDao`, `CategoryDao`, `GroupDao`, `RoomBudgetRepository`, `OfflineGroupRepository`)
- DataStore (cài đặt tiền tệ, theme...)
- WorkManager, `ReportExporter` (PDF/XLSX/CSV) & Backup/Restore AES-256
