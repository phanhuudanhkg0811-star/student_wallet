# Thư mục `core/domain/`

Chứa các thành phần nghiệp vụ dùng chung:
- Model chuẩn (`Transaction`, `Category`, `Budget`, `GroupModels` gồm `ExpenseGroup`, `GroupMember`, `GroupExpense`, `DebtSettlement`, `GroupActivityEvent`, `SettlementTransfer`...)
- Interface Repository để các feature gọi qua tầng này (`TransactionRepository`, `GroupRepository`, `SettingsRepository`, `TransactionEditor`)
- Hợp đồng xuất báo cáo (`ReportExporter`, `ReportDocument`, `ExportFormat`) và các thuật toán thuần Kotlin dùng chung
