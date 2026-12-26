const PAY_RETURN = `<!doctype html>
<html lang="vi">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex">
<title>Quay lại Student Wallet</title>
<style>
  :root { color-scheme: light dark; }
  body { font: 17px/1.5 system-ui, sans-serif; max-width: 26rem; margin: 15vh auto 0; padding: 0 1.25rem; text-align: center; }
  h1 { font-size: 1.4rem; margin: 0 0 .5rem; }
  a { display: block; margin-top: 1.5rem; padding: .9rem 1rem; border-radius: .9rem; background: #1552d6; color: #fff; font-weight: 600; text-decoration: none; }
</style>
</head>
<body>
<h1>Quay lại Student Wallet</h1>
<p>Trang này không xác nhận giao dịch. Xem kết quả trong ứng dụng ngân hàng, rồi ghi khoản chi trong Ví.</p>
<a href="studentwallet://pay-return">Mở Student Wallet</a>
</body>
</html>
`;

/** Shown after the bank app. It ignores anything added to the address and proves nothing. */
export function payReturnPage(): Response {
  return new Response(PAY_RETURN, {
    headers: {
      "Content-Type": "text/html; charset=utf-8",
      "Content-Security-Policy": "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
      "Referrer-Policy": "no-referrer",
      "X-Content-Type-Options": "nosniff",
    },
  });
}
