import { mkdirSync, writeFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'

// Each file fits the 5,000-transaction import limit. Notes stay unique across batches.
const out = new URL('../feature/transaction/build/samples/', import.meta.url)
mkdirSync(out, { recursive: true })
for (let batch = 0; batch < 2; batch++) {
  const opening = 500_000_000 - batch * 225_000_000
  const lines = [
    'Dữ liệu giả lập StudentWallet',
    'Số dư đầu kỳ;' + opening,
    'Ngày giao dịch;Ghi nợ;Ghi có;Nội dung',
  ]
  for (let i = batch * 5000; i < (batch + 1) * 5000; i++) {
    const note = i % 10 === 0 ? 'Cơm trưa' : 'Cà phê'
    lines.push('01/01/2027;45000;;' + note + ' ' + i)
  }
  lines.push('Số dư cuối kỳ;' + (opening - 225_000_000))
  const csv = new URL('statement-5000-' + (batch + 1) + '.csv', out)
  writeFileSync(csv, lines.join('\r\n') + '\r\n', 'utf8')
  console.log(fileURLToPath(csv))
}
