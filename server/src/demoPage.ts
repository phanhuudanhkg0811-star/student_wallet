/**
 * Lightweight browser simulator for testing 2-person Linked Group flows & Firebase FCM Remote Push
 * from a PC browser while holding only 1 physical Android phone.
 * Uses only the real authenticated REST APIs (`/api/auth/*`, `/api/groups/*`).
 */
export function renderDemoPageHtml(opts: { fcmConfigured: boolean; googleOidcConfigured: boolean }): string {
  return `<!doctype html>
<html lang="vi">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>Student Wallet — Giả lập Người B (Test FCM 2 máy)</title>
  <style>
    * { box-sizing: border-box; }
    body { font-family: system-ui, -apple-system, sans-serif; max-width: 860px; margin: 24px auto; padding: 0 16px 48px; color: #142820; background: #f3f9f5; }
    .card { background: #fff; border: 1px solid #d7e6dc; border-radius: 14px; padding: 18px 20px; margin-bottom: 16px; box-shadow: 0 2px 8px rgba(0, 80, 55, 0.04); }
    h1 { color: #00654c; margin: 0 0 6px; font-size: 1.4rem; }
    h2 { color: #0f4c3a; margin: 0 0 12px; font-size: 1.08rem; }
    .row { display: flex; gap: 10px; flex-wrap: wrap; align-items: center; }
    .col { flex: 1; min-width: 180px; }
    label { display: block; font-size: 12px; font-weight: 600; color: #3a5a4d; margin-bottom: 4px; }
    input, select { width: 100%; padding: 9px 11px; border: 1px solid #c5dacd; border-radius: 9px; font-size: 14px; background: #fbfdfb; }
    button { border: 0; border-radius: 9px; padding: 10px 15px; font-weight: 600; font-size: 13.5px; cursor: pointer; background: #00654c; color: #fff; }
    button:hover { background: #00503c; }
    button.secondary { background: #e4f2ea; color: #00503c; }
    button.warn { background: #c96a00; color: #fff; }
    .badge { display: inline-block; padding: 3px 10px; border-radius: 99px; font-size: 12px; font-weight: 700; }
    .ok { background: #d6f5e5; color: #00654c; }
    .off { background: #fde7e7; color: #a12020; }
    .muted { color: #546e63; font-size: 13px; }
    pre { background: #0f1f1a; color: #c9f2df; padding: 12px; border-radius: 10px; overflow: auto; font-size: 12.5px; max-height: 260px; margin: 8px 0 0; }
    .member-item, .transfer-item { border: 1px solid #dfece4; border-radius: 10px; padding: 10px 12px; margin-top: 8px; display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; }
    .hidden { display: none; }
  </style>
</head>
<body>
  <div class="card">
    <div class="row" style="justify-content:space-between;">
      <div>
        <h1>Student Wallet — Giả lập Người B trên máy tính</h1>
        <div class="muted">Dùng trình duyệt này đóng vai <b>Người B</b> để bắn thông báo <b>Firebase FCM</b> thật sang điện thoại <b>Người A</b> (kể cả khi bạn vuốt tắt hẳn app trên điện thoại!).</div>
      </div>
      <div>
        <span class="badge ${opts.fcmConfigured ? "ok" : "off"}">FCM: ${opts.fcmConfigured ? "ACTIVE" : "OFF"}</span>
        <span class="badge ${opts.googleOidcConfigured ? "ok" : "off"}">Google OIDC: ${opts.googleOidcConfigured ? "ACTIVE" : "OFF"}</span>
      </div>
    </div>
  </div>

  <div class="card">
    <h2>Bước 1: Đăng nhập vai Người B (trên máy tính)</h2>
    <div class="row">
      <div class="col"><label>Tên hiển thị Người B</label><input id="name" value="Minh Bạn B (PC)" /></div>
      <div class="col"><label>Email Người B</label><input id="email" value="banb@studentwallet.local" /></div>
      <div class="col"><label>Mật khẩu</label><input id="password" type="password" value="123456" /></div>
    </div>
    <div class="row" style="margin-top:10px;">
      <button onclick="loginOrRegister()">Đăng nhập / Tạo nhanh Người B</button>
      <span id="authStatus" class="muted">Chưa đăng nhập</span>
    </div>
  </div>

  <div id="workspace" class="hidden">
    <div class="card">
      <h2>Bước 2: Vào nhóm bằng mã mời từ điện thoại (SW-XXXXXX)</h2>
      <div class="row">
        <div class="col"><label>Mã mời nhóm</label><input id="inviteCode" placeholder="Ví dụ: SW-AB12CD" /></div>
        <button style="margin-top:18px;" onclick="joinGroup()">Tham gia nhóm (+ bắn push)</button>
        <button class="secondary" style="margin-top:18px;" onclick="loadGroups()">Tải danh sách nhóm</button>
      </div>
      <div style="margin-top:12px;">
        <label>Chọn nhóm đang test</label>
        <select id="groupSelect" onchange="loadGroupDetail()"></select>
      </div>
    </div>

    <div id="groupPanel" class="hidden">
      <div class="card">
        <h2>Bước 3: Người B thao tác để bắn FCM sang điện thoại Người A</h2>
        <div class="muted" style="margin-bottom:10px;">Hãy thử <b>vuốt tắt hẳn app trên điện thoại</b> rồi bấm các nút bên dưới — nếu điện thoại vẫn đổ chuông thì 100% đi qua Firebase FCM!</div>

        <div class="row" style="margin-bottom:12px;">
          <div class="col"><label>Khoản chi mới do Người B trả</label><input id="expTitle" value="Bún bò & trà đào" /></div>
          <div class="col"><label>Tổng tiền (VND)</label><input id="expAmount" type="number" value="100000" /></div>
          <button style="margin-top:18px;" onclick="addExpense()">Thêm khoản chi (+ bắn FCM)</button>
        </div>

        <div id="membersBox"></div>
        <div id="transfersBox" style="margin-top:12px;"></div>
      </div>
    </div>
  </div>

  <div class="card">
    <h2>Nhật ký kết quả đẩy thực tế (xem FCM vs SSE)</h2>
    <div class="muted"><code>deliveredTokens &gt;= 1</code> nghĩa là <b>Google Firebase FCM đã nhận &amp; gửi thành công</b> tới điện thoại.</div>
    <pre id="logBox">Sẵn sàng...</pre>
  </div>

  <script>
    let token = sessionStorage.getItem("sw_demo_token") || "";
    let currentUser = null;
    let currentDetail = null;

    function log(title, payload) {
      const box = document.getElementById("logBox");
      const ts = new Date().toLocaleTimeString("vi-VN");
      const text = typeof payload === "string" ? payload : JSON.stringify(payload, null, 2);
      box.textContent = "[" + ts + "] " + title + "\\n" + text + "\\n\\n" + box.textContent;
    }

    async function api(path, method = "GET", body = null) {
      const headers = { "Content-Type": "application/json" };
      if (token) headers["Authorization"] = "Bearer " + token;
      const res = await fetch(path, { method, headers, body: body ? JSON.stringify(body) : undefined });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) throw new Error(data.error || ("HTTP " + res.status));
      return data;
    }

    async function loginOrRegister() {
      const displayName = document.getElementById("name").value.trim();
      const email = document.getElementById("email").value.trim();
      const password = document.getElementById("password").value;
      try {
        let data;
        try {
          data = await api("/api/auth/login", "POST", { email, password });
        } catch {
          data = await api("/api/auth/register", "POST", {
            email, password, displayName,
            bankBin: "970422", bankName: "MB Bank", accountNumber: "0987654321", accountName: displayName.toUpperCase()
          });
        }
        token = data.token;
        currentUser = data.user;
        sessionStorage.setItem("sw_demo_token", token);
        document.getElementById("authStatus").textContent = "Đang đăng nhập: " + currentUser.displayName + " (ID #" + currentUser.id + ")";
        document.getElementById("workspace").classList.remove("hidden");
        log("Đăng nhập Người B thành công", { userId: currentUser.id, displayName: currentUser.displayName });
        await loadGroups();
      } catch (e) {
        log("Lỗi đăng nhập", e.message);
      }
    }

    async function loadGroups() {
      try {
        const data = await api("/api/groups");
        const sel = document.getElementById("groupSelect");
        sel.replaceChildren();
        for (const g of data.groups || []) {
          const opt = document.createElement("option");
          opt.value = g.id;
          opt.textContent = "#" + g.id + " — " + g.name + " (" + g.inviteCode + ")";
          sel.appendChild(opt);
        }
        if (sel.options.length > 0) {
          document.getElementById("groupPanel").classList.remove("hidden");
          await loadGroupDetail();
        }
      } catch (e) {
        log("Lỗi tải nhóm", e.message);
      }
    }

    async function joinGroup() {
      const inviteCode = document.getElementById("inviteCode").value.trim();
      if (!inviteCode) return;
      try {
        const detail = await api("/api/groups/join", "POST", { inviteCode });
        log("Đã tham gia nhóm (điện thoại Người A sẽ nhận push MEMBER_JOINED)", { groupId: detail.group.id, name: detail.group.name });
        await loadGroups();
        document.getElementById("groupSelect").value = String(detail.group.id);
        renderDetail(detail);
      } catch (e) {
        log("Lỗi tham gia nhóm", e.message);
      }
    }

    async function loadGroupDetail() {
      const groupId = document.getElementById("groupSelect").value;
      if (!groupId) return;
      try {
        const detail = await api("/api/groups/" + groupId);
        renderDetail(detail);
      } catch (e) {
        log("Lỗi tải chi tiết nhóm", e.message);
      }
    }

    function renderDetail(detail) {
      currentDetail = detail;
      document.getElementById("groupPanel").classList.remove("hidden");
      const mBox = document.getElementById("membersBox");
      mBox.replaceChildren();
      const mHeader = document.createElement("b");
      mHeader.textContent = "Thành viên trong nhóm:";
      mBox.appendChild(mHeader);
      for (const m of detail.members || []) {
        const div = document.createElement("div");
        div.className = "member-item";
        const info = document.createElement("div");
        const nameEl = document.createElement("b");
        nameEl.textContent = String(m.displayName || "");
        info.appendChild(nameEl);
        const roleText = m.isCurrentUser ? " (Bạn — PC)" : m.isGuest ? " (Offline)" : " (Online — Điện thoại)";
        info.appendChild(document.createTextNode(roleText));
        const balEl = document.createElement("div");
        balEl.className = "muted";
        balEl.textContent = "Số dư ròng: " + Number(m.netBalance).toLocaleString("vi-VN") + " đ";
        info.appendChild(balEl);
        div.appendChild(info);
        if (!m.isCurrentUser && !m.isGuest) {
          const btnWrap = document.createElement("div");
          btnWrap.className = "row";
          const remindBtn = document.createElement("button");
          remindBtn.className = "warn";
          remindBtn.textContent = "Nhắc thanh toán 50.000đ (Bắn FCM)";
          remindBtn.onclick = () => sendReminder(m.userId, 50000);
          const settleBtn = document.createElement("button");
          settleBtn.className = "secondary";
          settleBtn.textContent = "Báo đã chuyển 50.000đ (Bắn FCM)";
          settleBtn.onclick = () => submitSettlement(m.userId, 50000);
          btnWrap.appendChild(remindBtn);
          btnWrap.appendChild(settleBtn);
          div.appendChild(btnWrap);
        }
        mBox.appendChild(div);
      }

      const tBox = document.getElementById("transfersBox");
      tBox.replaceChildren();
      const tHeader = document.createElement("b");
      tHeader.textContent = "Đề xuất tất toán Min-Cash Flow:";
      tBox.appendChild(tHeader);
      if (!detail.suggestedTransfers || detail.suggestedTransfers.length === 0) {
        const empty = document.createElement("div");
        empty.className = "muted";
        empty.textContent = "Nhóm đang cân bằng (0 đ nợ).";
        tBox.appendChild(empty);
      } else {
        for (const t of detail.suggestedTransfers) {
          const div = document.createElement("div");
          div.className = "transfer-item";
          const row = document.createElement("div");
          const fromEl = document.createElement("b");
          fromEl.textContent = String(t.fromDisplayName || "");
          const toEl = document.createElement("b");
          toEl.textContent = String(t.toDisplayName || "");
          const amtEl = document.createElement("b");
          amtEl.textContent = Number(t.amount).toLocaleString("vi-VN") + " đ";
          row.appendChild(fromEl);
          row.appendChild(document.createTextNode(" → "));
          row.appendChild(toEl);
          row.appendChild(document.createTextNode(": "));
          row.appendChild(amtEl);
          div.appendChild(row);
          if (t.isCurrentUserCreditor && !t.fromIsGuest) {
            const b = document.createElement("button");
            b.className = "warn";
            b.textContent = "Nhắc " + t.fromDisplayName + " trả " + Number(t.amount).toLocaleString("vi-VN") + "đ";
            b.onclick = () => sendReminder(t.fromUserId, t.amount);
            div.appendChild(b);
          } else if (t.isCurrentUserDebtor && !t.toIsGuest) {
            const b = document.createElement("button");
            b.textContent = "Báo đã chuyển " + Number(t.amount).toLocaleString("vi-VN") + "đ cho " + t.toDisplayName;
            b.onclick = () => submitSettlement(t.toUserId, t.amount);
            div.appendChild(b);
          }
          tBox.appendChild(div);
        }
      }
    }

    async function addExpense() {
      if (!currentDetail) return;
      const title = document.getElementById("expTitle").value.trim();
      const totalAmount = Number(document.getElementById("expAmount").value);
      try {
        const detail = await api("/api/groups/" + currentDetail.group.id + "/expenses", "POST", {
          title, totalAmount, splitMode: "EQUAL"
        });
        renderDetail(detail);
        log("Đã thêm khoản chi '" + title + "' (" + totalAmount.toLocaleString("vi-VN") + " đ)", "Kiểm tra terminal server hoặc điện thoại Người A để xem FCM!");
      } catch (e) {
        log("Lỗi thêm khoản chi", e.message);
      }
    }

    async function sendReminder(toUserId, amount) {
      if (!currentDetail) return;
      try {
        const res = await api("/api/groups/" + currentDetail.group.id + "/remind", "POST", {
          toUserId, amount, message: "Chuyển sớm giúp mình nha!"
        });
        log("KẾT QUẢ BẮN PUSH NHẮC THANH TOÁN", res.pushNotice);
      } catch (e) {
        log("Lỗi nhắc thanh toán", e.message);
      }
    }

    async function submitSettlement(toUserId, amount) {
      if (!currentDetail) return;
      try {
        const res = await api("/api/groups/" + currentDetail.group.id + "/settlements", "POST", {
          toUserId, amount, note: "Mình vừa chuyển khoản xong từ PC demo"
        });
        renderDetail(res.detail);
        log("KẾT QUẢ BẮN PUSH BÁO ĐÃ CHUYỂN TIỀN", res.pushNotice);
      } catch (e) {
        log("Lỗi báo đã chuyển", e.message);
      }
    }

    if (token) {
      api("/api/auth/me").then((d) => {
        currentUser = d.user;
        document.getElementById("authStatus").textContent = "Đang đăng nhập: " + currentUser.displayName + " (ID #" + currentUser.id + ")";
        document.getElementById("workspace").classList.remove("hidden");
        loadGroups();
      }).catch(() => { token = ""; sessionStorage.removeItem("sw_demo_token"); });
    }
  </script>
</body>
</html>`;
}
