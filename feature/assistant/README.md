# Module `:feature:assistant` — Phi Hoang Duc

**Feature 14: AI Personal Finance Assistant (Conversational & Voice)**

See the [Vietnamese F14 test guide](../../docs/assistant-manual-test.md) for routing examples, limits, test data and known issues.

Users type or speak Vietnamese ("bún bò 35k", "tháng này ăn uống hết bao nhiêu?").
The request is routed through a hybrid pipeline:

1. `ConversationResolver` handles follow-ups, batches and planning. `RuleBasedIntentParser` handles quick entries and common questions on the device.
2. A cloud `AiProvider` (Gemini via Firebase AI Logic) handles ambiguous sentences after user consent and only
   returns a structured `AssistantIntent`.
3. `LocalAnswerEngine` and `FinancialInsightEngine` calculate figures on the device. Only the current question and classification instructions go to Gemini. Avoid including private details in a question.
4. Review drafts and budget limits before confirming a write. Batch inserts and new budgets use atomic database operations.

Builds with `app/google-services.json` can use Firebase. Without that file, the app and assistant
run with on-device intent parsing.

Package layout: `domain/` (contracts, pure Kotlin), `data/` (rule parser, quota store, cloud
provider), `ui/` (MVI contract, ViewModel, Compose screen), `di/` (Koin module).
