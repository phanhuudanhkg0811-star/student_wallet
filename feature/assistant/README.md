# Module `:feature:assistant` — Phi Hoang Duc

**Feature 14: AI Personal Finance Assistant (Conversational & Voice)**

See the [Vietnamese F14 B+ test guide](../../docs/assistant-manual-test.md) for routing examples, limits, test data and known issues.

Users type or speak Vietnamese ("bún bò 35k", "tháng này ăn uống hết bao nhiêu?").
The request is routed through a hybrid pipeline:

1. `ConversationResolver` handles follow-ups, batches and planning. `RuleBasedIntentParser` handles quick entries and common questions on the device.
2. A cloud `AiProvider` (Gemini via Firebase AI Logic) handles ambiguous sentences after user consent and only
   returns a structured `AssistantIntent`.
3. `LocalAnswerEngine` and `FinancialInsightEngine` calculate figures on the device. Gemini receives the current question and classification instructions. A separate opt-in enables one previous task label for this session. The app does not attach ledger rows or chat history. Avoid including private details in a question.
4. `SpokenMoney` distinguishes prices such as “buffet 1 lốp” from physical quantities such as “thay 1 lốp xe”. `ScenarioMath` computes reductions, possible recurring expenses and savings goals. `GuidedRequestMapper` verifies evidence for each model-selected operation before any local calculation.
5. Review drafts and budget limits before confirming a write. Batch inserts and new budgets use atomic database operations.

Builds with `app/google-services.json` can use Firebase. Without that file, the app and assistant
run with on-device intent parsing.

Package layout: `domain/` (contracts, pure Kotlin), `data/` (rule parser, quota store, cloud
provider), `ui/` (MVI contract, ViewModel, Compose screen), `di/` (Koin module).
