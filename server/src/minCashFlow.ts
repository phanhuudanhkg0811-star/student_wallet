export interface NetBalance {
  userId: number;
  netAmount: number; // positive = owed money (creditor), negative = owes money (debtor)
}

export interface TransferSuggestion {
  fromUserId: number;
  toUserId: number;
  amount: number;
}

/**
 * Greedy Min-Cash Flow algorithm minimizing the number of settlement transfers.
 * Mirrors Android's MinCashFlowOptimizer so server and offline balances always match.
 */
export function computeMinCashFlow(balances: NetBalance[]): TransferSuggestion[] {
  const creditors = balances
    .filter((b) => b.netAmount > 0)
    .map((b) => ({ userId: b.userId, remaining: b.netAmount }));
  const debtors = balances
    .filter((b) => b.netAmount < 0)
    .map((b) => ({ userId: b.userId, remaining: -b.netAmount }));

  const transfers: TransferSuggestion[] = [];

  while (creditors.length > 0 && debtors.length > 0) {
    creditors.sort((a, b) => b.remaining - a.remaining || a.userId - b.userId);
    debtors.sort((a, b) => b.remaining - a.remaining || a.userId - b.userId);

    const topCreditor = creditors[0];
    const topDebtor = debtors[0];
    const settled = Math.min(topCreditor.remaining, topDebtor.remaining);

    if (settled <= 0) break;

    transfers.push({
      fromUserId: topDebtor.userId,
      toUserId: topCreditor.userId,
      amount: settled,
    });

    topCreditor.remaining -= settled;
    topDebtor.remaining -= settled;

    if (topCreditor.remaining === 0) creditors.shift();
    if (topDebtor.remaining === 0) debtors.shift();
  }

  return transfers;
}
