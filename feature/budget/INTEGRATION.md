# StudentWallet budget integration

The budget tables use the shared AppDatabase (currently Room v4; the 1→2 migration adds plans, limits, notification tiers, reallocation history, saving goals, contributions and bank import fingerprints; `MIGRATION_3_4` adds secondary indexes for hot ledger, budget, and group queries). Reallocation and saving contributions use atomic Room transactions. Moving money into a saving goal reduces available funds without generating an expense.

The application starts BudgetAlertMonitor. It observes both repositories and records successfully delivered tiers. Delivery depends on Android notification permission and the app process being active. Home and Glance now observe the shared monthly budget and saved amounts. Widget refreshes on transactions, settings, limit or saved amount changes. The monthly limit uses the sum of category limits for the exact calendar-month plan. When unavailable, the repository returns null for the existing widget fallback.

Bank recognition is opt-in and only processes user-selected apps. The local inbox requires confirmation before writing through TransactionRepository. Room prevents replay of an already imported notification. Similar recent transactions prompt a warning across entry sources. Validate the parser against anonymized examples from the banks selected for the demo.

Prototype SharedPreferences drafts remain separate. Simulated savings do not become real balances. Create real plans and goals through the Budget tab.

Run testDebugUnitTest, :app:assembleDebug and :feature:budget:lintDebug. On Android, verify upgrading from Room v1, funding and withdrawing from a goal, alert permission denial and regrant, and receiving a bank notification from an allowed app.
