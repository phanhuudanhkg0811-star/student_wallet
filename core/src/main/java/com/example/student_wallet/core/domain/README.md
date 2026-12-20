# Thư mục `core/domain/`

Chứa các thành phần nghiệp vụ dùng chung:

- Model chuẩn (`Transaction`, `Category`, `Budget`, `GroupModels` gồm `ExpenseGroup`, `GroupMember`, `GroupExpense`, `DebtSettlement`, `GroupActivityEvent`, `SettlementTransfer`..., `WalletSettings`, `CurrencyOption`, `AppLanguage`, `AmountPolicy`)
- Interface Repository để các feature gọi qua tầng này (`TransactionRepository`, `TransactionEditor`, `BudgetRepository`, `GroupRepository`, `SettingsRepository`, `BankTransactionWriter`, `ReceiptLinks`)
- Hợp đồng xuất báo cáo (`ReportExporter`, `ReportDocument`, `ReportKpiCard`, `ReportBarChart`, `ReportTableSection`, `ExportFormat`)
- Định dạng tiền tệ (`MoneyFormatter`) và bộ xử lý QR EMVCo/VietQR dùng chung (`domain/payment/`: TLV, CRC16, parser/builder VietQR)
