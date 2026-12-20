# Thư mục `core/ui/`

Chứa giao diện dùng chung:

- `theme/`: Màu sắc (`Color.kt`, `FinanceColors.kt`), Kiểu chữ (`Type.kt`), Shape (`Shape.kt`), `Theme.kt`
- `motion/`: `WalletMotion` (spring, duration chuẩn và `rememberReducedMotionEnabled` theo cài đặt hệ thống)
- `locale/`: `AppLanguageProvider` (`ProvideAppLanguage`, `LocalAppLocale`) và `CategoryLocalizer`
- `components/`: Các Composable dùng ở nhiều nơi (`MoneyText`, `BudgetProgressBar`, `FinoraCard`, `TransactionRow`, `QrCodeImage`, `ThousandsGroupingVisualTransformation`...)
