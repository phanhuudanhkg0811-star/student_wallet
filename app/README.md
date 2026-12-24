# Module `:app`

Module khởi chạy chính của ứng dụng:

- Kết nối `:core` và 6 module trong `feature/` (`transaction`, `scanner`, `assistant`, `budget`, `group`, `security`).
- `StudentWalletApplication.kt`: khởi tạo Koin (`coreModule` + các module feature), `BudgetAlertMonitor`, lifecycle theo dõi foreground/background cho `AppLockManager`, và Firebase/App Check khi có `google-services.json`.
- `MainActivity.kt`: Bottom Navigation Bar 5 tab (`Ví`, `Giao dịch`, `Ngân sách`, `Nhóm`, `Cài đặt` — tự bản địa hóa qua `ProvideAppLanguage`/`AppLocaleManager`, nhấn lại tab Nhóm để quay về Group Hub) cùng các route phụ: màn chào mừng, Trợ lý AI, Scanner/VietQR, Nhật ký kỷ luật (Audit Journal), màn khóa ứng dụng.
- `ui/home`, `ui/welcome`, `ui/navigation` và `AndroidManifest.xml`.
