# Thư mục `core/data/`

Chứa phần lưu trữ offline dùng chung cho toàn app:

- F02 dùng `WalletDao` và `WalletRepository`. Migration 5 → 6 tạo `wallets`, `wallet_movements` và gắn giao dịch cũ vào ví 1. Phí là giao dịch chi được bảo vệ, chỉ hoàn tác được từ lịch sử chuyển tiền.
- Room Database (`AppDatabase` v7 + `AutoMigration(1 -> 2)` cho Budget/Savings + `MIGRATION_2_3` không phá hủy dữ liệu cá nhân, thêm các bảng Group `N-N`: `groups`, `members`, `group_members`, `group_expenses`, `group_expense_splits`, `group_expense_items`, `group_settlements`, `group_activity_events` + `MIGRATION_3_4` thêm chỉ mục phụ cho truy vấn nóng của sổ cái/ngân sách/nhóm)
- DAO & Repository triển khai (`BudgetDao`, `TransactionDao`, `CategoryDao`, `GroupDao`, `RoomBudgetRepository`, `OfflineTransactionRepository`, `OfflineGroupRepository`, `RoomBankTransactionWriter`)
- `DataStoreSettingsRepository` (Preferences DataStore cho ngôn ngữ `AppLanguage`, tiền tệ, theme, dynamic color) & `locale/AppLocaleManager` (áp dụng locale hệ thống/tùy chọn)
- Bộ ghi báo cáo đa mục (`PdfReportWriter`, `XlsxReportWriter`, `CsvReportWriter`, `AndroidReportExporter`) hỗ trợ KPI card, biểu đồ thanh ngang và nhiều bảng dữ liệu

Không nằm ở đây: chỉ mục tìm kiếm Room FTS4 trong bộ nhớ (thuộc `:feature:transaction`), backup/restore AES-256 (thuộc `:feature:security`), WorkManager định kỳ (thuộc `:feature:transaction`).

Room v7 thêm `statement_batches`, `ledger_presets`, `transactions.importId` và `transactions.scheduleId` qua `MIGRATION_6_7`. Giao dịch cũ giữ nguyên và không tự gán vào lịch hay lần nhập mới.
