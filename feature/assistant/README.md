# Module `:feature:assistant` — Phi Hoang Duc

**Feature 14: AI Personal Finance Assistant (Conversational & Voice)**

Users type or speak Vietnamese ("bún bò 35k", "tháng này ăn uống hết bao nhiêu?").
The request is routed through a hybrid pipeline:

1. `RuleBasedIntentParser` (on-device, offline) handles quick entries and common questions.
2. A cloud `AiProvider` (Gemini via Firebase AI Logic) handles ambiguous sentences after user consent and only
   returns a structured `AssistantIntent`.
3. `AnswerEngine` computes every number locally from Room, so transactions never leave the device
   and the LLM never invents figures.
4. Write actions (`AddTransaction`) always open a confirmation sheet before saving.

Builds with `app/google-services.json` can use Firebase. Without that file, the app and assistant
run with on-device intent parsing.

Package layout: `domain/` (contracts, pure Kotlin), `data/` (rule parser, quota store, cloud
provider), `ui/` (MVI contract, ViewModel, Compose screen), `di/` (Koin module).
