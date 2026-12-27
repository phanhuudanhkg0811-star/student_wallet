# Module `:feature:security` — Phan Huu Danh (6 tính năng)

Chứa giao diện & logic xử lý cho cụm **Bảo mật, Sao lưu, Cài đặt, Widget & Audit**:

- **Feature 05:** Quick Expense Entry from Glance Widget (Translucent Dialog)
- **Feature 12:** Financial Discipline Audit Journal (Score 0–100 & Heatmap Calendar)
- **Feature 27:** Glance AppWidget for Balance & Daily Spending (`2x2`, `4x1`, `4x2`)
- **Feature 28:** Biometric & 6-Digit PIN App Lock (PBKDF2, Auto-lock 30s)
- **Feature 29:** AES-256 Encrypted Backup & Restore (`.wallet` + SHA-256)
- **Feature 30:** 10-Language Switcher (`AppLanguage`), Currency (`VND/USD/EUR`), Dark/Light Theme & Personal Report Export (PDF / `.xlsx` / CSV)

## Cấu trúc gói (`com.example.student_wallet.feature.security`)

- Gốc: `SecurityContract.kt`, `SecurityViewModel.kt`, `SecurityScreen.kt`, `PersonalReportBuilder.kt`, `di/SecurityModule.kt`
- `audit/`: `AuditJournalScreen.kt`, `AuditJournalViewModel.kt`, `AuditJournalAnalyzer.kt`, `AuditModels.kt`
- `backup/`: `WalletBackupManager.kt`, `WalletBackupArchive.kt`, `WalletCrypto.kt`, `WalletRestoreOperations.kt`
- `biometric/`, `crypto/`, `data/`, `lock/`: `BiometricPromptHelper.kt`, `PinHasher.kt`, `KeystoreSecretProtector.kt`, `SecurityLockStore.kt`, `AppLockManager.kt`
- `ui/`: `AppLockScreen.kt`, `AccountSettingsPage.kt`, `AccountSettingsViewModel.kt`, `GoogleOidcSignInHelper.kt`, `LanguageSettingsPage.kt`, `CategoryColorsPage.kt`, `WalletSettingsMenu.kt`, `BackupRestoreCard.kt`, `HomeWidgetCard.kt`, ...
- `widget/`: `WalletGlanceWidget.kt`, `QuickAddWidgetActivity.kt`, `WalletWidgetAutoSync.kt`, `WalletWidgetUpdater.kt`
