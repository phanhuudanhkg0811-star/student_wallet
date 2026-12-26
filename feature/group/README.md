# Module `:feature:group` — Nguyen Anh Thai

Chứa giao diện và logic cho **Chia tiền nhóm và tất toán nợ** theo phong cách Finora Emerald (tích hợp với Room v4 trong `:core`, DI qua `groupModule` trong Koin, và MVI qua `GroupViewModel`):

## Tính năng đã triển khai

- **Feature 19 — Quản lý nhóm và thành viên:**
  - Tạo/sửa nhóm (`ROOMMATE`, `TRAVEL`, `CUSTOM`), tái sử dụng hồ sơ thành viên (`MemberEntity`) qua nhiều nhóm (`GroupMemberCrossRef` với `role = ADMIN | MEMBER`, `status = ACTIVE | FORMER`).
  - Bảo vệ toàn vẹn công nợ: chặn xóa nhóm hoặc xóa hẳn thành viên khi số dư khác `0 đ`; thành viên từng có giao dịch được chuyển sang `FORMER`; hỗ trợ Lưu trữ (`Archive`) / Mở lại (`Unarchive`).
- **Feature 20 — Chia tiền 4 chế độ (không lệch):**
  - `ExpenseSplitCalculator` hỗ trợ **Chia đều (`EQUAL`)**, **Theo phần trăm (`PERCENTAGE` - 10,000 bps)**, **Số tiền cố định (`FIXED`)**, và **Theo từng món (`BY_ITEM`)**.
  - Khi chia theo món, ứng dụng tự cộng lại tổng mỗi lần thêm hoặc xóa món. Nếu bạn đã nhập tổng hoặc chọn một mức tiền có sẵn, ứng dụng giữ số đó để đối chiếu. Xóa số tiền đã nhập để bật lại tính tổng tự động.
  - Đảm bảo tổng các phần luôn khớp chính xác, phân bổ phần dư theo thứ tự ưu tiên người trả tiền trước và hiển thị theo đơn vị tiền đã chọn.
- **Feature 21 — Tối ưu hóa công nợ và Handoff VietQR (Feature 22):**
  - `MinCashFlowOptimizer` rút gọn đề xuất trả nợ xuống tối đa $\le N - 1$ giao dịch trực tiếp (`DebtFlowConnector` Canvas + nút **Đánh dấu đã trả**).
  - Hỗ trợ thanh toán từng phần hoặc toàn phần thủ công, thẻ chúc mừng khi số dư bằng không, và tùy chọn mở màn thanh toán **VietQR** qua callback từ `:app` (`ScannerRoutes.DEBT`).
- **Feature 23 — Xuất báo cáo tất toán ngoại tuyến (`PDF`, `.xlsx`, `CSV`):**
  - `GroupSettlementReportBuilder` chuyển dữ liệu nhóm sang `ReportDocument` đa mục (thẻ KPI, biểu đồ thanh ngang, bảng số dư, đề xuất chuyển khoản, chi tiết khoản chi) dùng chung với `ReportExporter` của `:core` và mở chia sẻ hệ thống qua `FileProvider`.
- **Feature 24 — Dòng thời gian bất biến & Hoàn tác an toàn (Safe Revert):**
  - Ghi lại đầy đủ lịch sử `EXPENSE`, `SETTLEMENT`, `REVERT_EXPENSE`, `REVERT_SETTLEMENT` kèm bộ lọc theo loại và thành viên.
  - Hoàn tác an toàn đánh dấu `isReverted` và thêm bản ghi đối ứng trong cùng transaction Room, tự động tính lại số dư tối ưu.
- **Chế độ Nhóm liên kết (Online) tùy chọn (`sync/` + [`server/`](../../server/README.md)):**
  - Chuyển đổi trực tiếp giữa **Cục bộ (Offline, mặc định)** và **Liên kết (Online)** ngay trong `GroupScreen`.
  - Hỗ trợ đăng nhập Google OIDC / Email, mã mời & QR, thành viên Online + Offline hỗn hợp, sinh VietQR theo hồ sơ ngân hàng, kiểm chứng biên lai 2 chiều, FCM remote push và biên nhận Gmail tùy chọn (dùng cả cho tất toán offline).
- **Feature 06 (`[TBD]`):** Tạm hoãn theo Q1 (`A`), cấu trúc `GroupDetailTab` được tách mô-đun để sẵn sàng mở rộng sau này.

## Cấu trúc gói (`com.example.student_wallet.feature.group`)

- `GroupContract.kt`: Định nghĩa `GroupUiState`, `GroupIntent`, `GroupEffect`, các sheet/dialog state và bộ lọc.
- `GroupViewModel.kt`: Điều phối luồng MVI, kết hợp reactive `Flow` từ `GroupRepository`, `SettingsRepository`, `ExpenseSplitCalculator`, `MinCashFlowOptimizer`, và `ReportExporter`.
- `GroupScreen.kt`: Entry point nối `GroupViewModel` và `GroupSyncViewModel`, chuyển chế độ Offline/Online, xử lý `BackHandler`, quay về Hub khi nhấn lại tab Nhóm, và ẩn toàn bộ modal overlay khi App Lock kích hoạt (`isAppLocked`).
- `di/GroupModule.kt`: Định nghĩa `groupModule` cho Koin (bao gồm `GroupViewModel`, `GroupSyncViewModel`, `GroupSyncApiClient`; `AccountSessionStore`/`AccountPushManager` được đăng ký từ `coreModule` trong `:core`).
- `domain/`: `ExpenseSplitCalculator.kt`, `MinCashFlowOptimizer.kt` (bao gồm `countUniqueRawDebtPairs` tính số cặp nợ duy nhất trước cấn trừ), `GroupSettlementReportBuilder.kt`.
- `sync/`: `GroupSyncViewModel.kt`, `GroupSyncApiClient.kt`, `GroupSyncModels.kt`, `GroupSyncFirebaseMessagingService.kt`, `ProofImageEncoder.kt`, `LinkedGroupWorkspace.kt`, `LinkedGroupSheets.kt`, `LinkedGroupSettlementSheets.kt`, `LinkedMutationQueue.kt` (phần tài khoản/push dùng chung nằm tại `:core` → `core/account/`).
- `ui/`: `GroupHubScreen.kt`, `GroupFormSheet.kt`, `GroupDetailScreen.kt`, `AddGroupExpenseSheet.kt`, `GroupSettlementSection.kt`, `GroupTimelineSection.kt`, `GroupExportSheet.kt`, và `ui/components/` (`GroupMotionComponents.kt`, `GroupErrorBanner.kt`, `MemberAvatar.kt`, `DebtFlowConnector.kt`).
- Các thành phần UI nâng cao (`002-group-ui-elevation`): đáy cuộn an toàn `GROUP_SCROLL_BOTTOM_CLEARANCE` (`112.dp`) + `GroupBottomFadeScrim`, `formatNonBreakingMoney`, `SlidingSegmentedPill` lò xo trượt mượt, `CleanProgressTrack`, `GroupSettlementDial` với 24 vạch quay, thẻ Hero vị thế `"Tôi"` theo nhóm đang hoạt động, và phản hồi xúc giác `GroupEffect.HapticConfirm`.

## Kiểm thử đơn vị

Chạy toàn bộ unit test của `:core` và `:feature:group`:

```powershell
$env:ANDROID_HOME="$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat :core:testDebugUnitTest :feature:group:testDebugUnitTest assembleDebug
```
