package com.example.student_wallet.feature.scanner.debt

import android.content.ActivityNotFoundException
import android.widget.Toast
import android.content.Intent
import android.provider.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

@Composable
internal fun NoticeDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Đối chiếu trên máy") },
        text = {
            Text("Android cấp quyền đọc thông báo trên máy. Ví chỉ xử lý ứng dụng bạn chọn, kể cả khi đóng màn hình. Dữ liệu được lưu cục bộ.\n\n" +
                "1. Cho phép Student Wallet đọc thông báo trong Cài đặt.\n" +
                "2. Mở Ngân sách → Nhận diện, bật đúng ứng dụng ngân hàng nhận tiền.\n" +
                "3. Nhắc người trả giữ nguyên mã SW trong nội dung.\n\n" +
                "Bạn có thể thu hồi quyền bất cứ lúc nào hoặc tự xác nhận khi thiếu thông báo.")
        },
        confirmButton = {
            val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            TextButton(onClick = {
                onDismiss()
                try {
                    context.startActivity(intent)
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, "Tìm Quyền đọc thông báo trong Cài đặt Android.", Toast.LENGTH_LONG).show()
                } catch (_: SecurityException) {
                    Toast.makeText(context, "Thiết bị giới hạn quyền này. Bạn có thể tự xác nhận.", Toast.LENGTH_LONG).show()
                }
            }) { Text("Mở cài đặt") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Đóng") } },
    )
}
