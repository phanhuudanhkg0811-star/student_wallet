# StudentWallet budget integration

Room v2 uses the shared AppDatabase. The 1→2 migration adds plans, limits, notification tiers, reallocation history, saving goals, contributions and bank import fingerprints. Reallocation and saving contributions use atomic Room transactions. Moving money into a saving goal reduces available funds without generating an expense.

The application starts BudgetAlertMonitor. It observes both repositories and records successfully delivered tiers. Delivery depends on Android notification permission and the app process being active. Home and Glance can consume BudgetRepository.observeMonthlyTotalLimit and SavingGoalRepository.observeTotalSavedAmount. The monthly limit uses the sum of category limits for the exact calendar-month plan. When unavailable, the repository returns null for the existing widget fallback. Danh owns wiring those APIs into Home and Glance.

Bank recognition is opt-in and only processes user-selected apps. The local inbox requires confirmation before writing through TransactionRepository. Room prevents replay of an already imported notification. Similar recent transactions prompt a warning across entry sources. Validate the parser against anonymized examples from the banks selected for the demo.

Prototype SharedPreferences drafts remain separate. Simulated savings do not become real balances. Create real plans and goals through the Budget tab.

Run testDebugUnitTest, :app:assembleDebug and :feature:budget:lintDebug. On Android, verify upgrading from Room v1, funding and withdrawing from a goal, alert permission denial and regrant, and receiving a bank notification from an allowed app.
