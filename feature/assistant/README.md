# Module `:feature:assistant` — Phi Hoang Duc

**Feature 14: AI Personal Finance Assistant (Conversational & Voice)**

See the [Vietnamese F14 B+ test guide](../../docs/assistant-manual-test.md) for routing examples, limits, test data and known issues.

Users type or speak Vietnamese ("bún bò 35k", "tháng này ăn uống hết bao nhiêu?").
The request is routed through a hybrid pipeline:

1. `ConversationResolver` handles follow-ups, batches and planning. `RuleBasedIntentParser` handles quick entries and common questions on the device.
2. A cloud `AiProvider` (Gemini via Firebase AI Logic) handles ambiguous sentences after user consent and only
   returns a structured `AssistantIntent`.
3. `LocalAnswerEngine` and `FinancialInsightEngine` calculate figures on the device. Gemini only says which calculation fits. It never receives an amount, a name, a note, a ledger row or an earlier message, except for totals when the user taps "Ask Gemini". A separate opt-in adds one previous task label for this session.
4. `SpokenMoney` distinguishes prices such as “buffet 1 lốp” from physical quantities such as “thay 1 lốp xe”. `ScenarioMath` computes reductions, possible recurring expenses and savings goals. `GuidedRequestMapper` verifies evidence for each model-selected operation before any local calculation.
5. Review drafts and budget limits before confirming a write. Batch inserts and new budgets use atomic database operations.

Builds with `app/google-services.json` can use Firebase. Without that file, the app and assistant
run with on-device intent parsing.

Package layout: `domain/` (contracts, pure Kotlin), `data/` (rule parser, quota store, cloud
provider), `ui/` (MVI contract, ViewModel, Compose screen), `di/` (Koin module).

## Three ways to an answer

| | Used for | Who does what |
|---|---|---|
| Device | entries, drafts, totals, comparisons, simple goals, anything with one figure as its answer | everything on the device, no limit |
| Gemini understands | open questions in words the rules do not place ("ví cứ xẹp lép") | Gemini picks the calculations, the device runs them |
| Gemini advises | "how do I ...", "am I ...", "what first" | Gemini also writes advice for several outcomes; the device shows the one whose condition is true |

`SemanticRequest` is what one sentence asks for: the question, its topics, what must stay, what not to suggest, how many ways, how
much each time, which period. The ledger, the payload and the choice of advice all read the same one. It also decides which
questions are open, also when the device has an answer that misses the point. Gemini reads the sentence itself, not this. `Reasoning` lists the questions the ledger answers
with more than one figure: two cuts side by side, a guess to check, what moved the total, whether something can be concluded.

`AdvicePlan` is what a reply may contain: up to 4 read-only tools, up to 3 pieces of advice each tied to a `Signal`, one next step. `AdviceEvidence`
decides which signals hold and lists every threshold. `AdviceText` rejects sentences with figures, unproven claims, judgements,
investing or borrowing. `AdviceFit` drops advice that is true but against a wish, off the topic or already given, and notes why; when
nothing fits, the reply says so. `AdviceComposer` writes the reply. Without Gemini the same analysis runs with a fixed plan and one of the
app's own 12 tips from `LocalTips`, labelled as made on the device.

`AdviceMemory` keeps the last request, the last plan and which kinds of advice were given or turned down, so "cách khác đi" can
use what Gemini already wrote before asking again. It never holds the chat, and it is gone when the conversation is.

## "Ask Gemini" under a reply

The rules can be wrong without knowing it, so the user can send the question of a device reply to Gemini with the totals of the
ledger. This is the only case in which figures leave the phone, and only by that tap.

| Step | Where |
|---|---|
| Totals for today, yesterday, this week, this month, last month, the same days of last month and the days the question names, plus the budget. Rounded to thousands, own categories as own1, own2, no entries or notes | `LedgerBrief`, `FinancialInsightEngine.brief` |
| Same guards, consent, limits and single request as every other question | `IntentRouter.askLedger`, `GeminiIntentProvider.askLedger` |
| Gemini writes `{month.out}` where a figure goes. The device fills in the exact amount and checks days, side, category, more or less, and over the limit. One mismatch and the reply is not shown | `LedgerReply` |

A question takes about 780 to 890 tokens (ten real requests on 2026-12-26, made-up ledger, `gemini-3.5-flash-lite`, 1.5 to 4.9 seconds).

What the check cannot see is a wrong reading of the question itself. The figures used are therefore listed with their days in a
card, and the chat carries a line that the assistant can be wrong. When Gemini fails, the device reply above still stands.

A day is read by `NamedDays` ("thứ hai", "ngày 25", "cuối tuần rồi") or `VietnameseDateParser`. A named day that cannot be read never
falls back to the month, and a reply says so when it had to choose the period itself. `EntryDay` puts an entry on the day it names
("ngày 17 đóng tiền trọ 2tr"); a day still to come stays a plan. A reply that names the Group or Transactions tab gets a button to it.

## Screens and the app around it

`AssistantLauncher` is the robot over the wallet. It greets once when the user comes back, gives one tip when the budget is opened, and
then rests. A tap opens `QuickChatSheet`; "Mở rộng" goes to `AssistantScreen`. Both show the same activity-scoped `AssistantViewModel`
through `ChatPane`, so there is one chat, one set of drafts and one input. `AssistantMood` maps the state of the chat to what the robot shows.

`AssistantViewModel` takes what the user does, reads the sentence and hands it on. The work is done by:

| Class | Does |
|---|---|
| `ChatSession` | messages, memory of the conversation, the one place where a reply is added |
| `TurnReplies` | carries out what a sentence means and words the reply |
| `DraftActions`, `DraftEditor` | buttons on a draft, the sheet for one entry, and every write to the ledger |
| `AdviceReplies` | open questions, with or without Gemini |
| `LedgerQuestion` | "Hỏi Gemini" under a reply |
| `GeminiUsage`, `CloudTexts` | consent, questions left today, and what is said when Gemini did not answer |

`AssistantHost` is how `:app` connects other features: the places that can be opened, a callback to open one, and the safe-to-spend figure
of the budget feature. Everything is optional. For a place nobody connected, the assistant describes the way and shows no button. An order
("quét mã QR") opens the screen; a question about how only offers it. The assistant never creates, pays or confirms anything there.
For a payment request the amount and the note of the sentence travel along (`ScannerRoutes.debtRequest`); the payer is never guessed.
`AssistantConnection.kt` in `:app` is that connection.

## Before anything reaches Gemini

`CloudInputGuard` (secrets, spam, orders to the model) → local rules → `CloudNeed` or `SemanticRequest` → enough on record to answer
at all → `CloudPayload` → consent → reservation in DataStore (`QuotaPolicy`) → one request, no retry → `CloudReplyCheck` →
calculation on the device.

`CloudPayload` is one of three kinds, and `NaturalText` decides which:

| Kind | When | What goes |
|---|---|---|
| SAFE | an ordinary question, nothing personal in it | the sentence as typed |
| MASKED | the same with figures of the user's own | the sentence, with `[INCOME]`, `[RENT]`, `[TARGET]`, `[MONTHS]`... in place of the figures |
| STRUCTURED | a name, a place, health, an own category, too many unknown words | codes for what was understood and at most 12 words from `CloudVocabulary`; nothing if a condition would be lost (`Fidelity`) |

The figures behind the labels never leave the phone. What cannot be told apart counts as personal. A follow-up also carries
`before` (what the last advice was about, as codes) and `tried` (kinds of advice turned down), never an
earlier message. The check is a list of words and will miss things, which is why the consent text says so. Google's terms for the
free tier forbid personal data, allow reviewers to read what is sent, and require users to be 18 or older.

Gemini answers with `ADVISE`, `ASK` (one question back) or `UNKNOWN`. `say` is one line to the user; `ops` may be empty when no
figure helps, and then the reply is only text. Every line goes through `AdviceText`. Plans are kept for ten minutes in memory under
a SHA-256 of payload and figures; the ledger is read again each time.

Limits: 10 requests and 20,000 tokens a day, 3 a minute, 5 seconds apart, 30 seconds before the same question, 500 characters in,
512 tokens out. A request reserves the larger of the estimate and the last five real sizes. These limits live on the phone and
protect the free quota from ordinary use. They are not a defence against a modified app, and one reply larger than any before it
can still end a day above the limit.

Raise `AssistantPreferences.CONSENT_VERSION` only when what is sent changes; everyone who agreed is then asked again.

Remote Config can only make things stricter. Gemini stays off until the switches were fetched once.

| Remote Config key | Default | Allowed |
|---|---|---|
| `ai_enabled` | true | anything but `true` switches Gemini off |
| `ai_emergency_disabled` | false | anything but `false` switches Gemini off |
| `ai_model` | `gemini-3.5-flash-lite` | also `gemini-3.1-flash-lite` |
| `ai_daily_request_limit` | 10 | 0 to 10 |
| `ai_daily_token_budget` | 20000 | 0 to 20000 |
| `ai_requests_per_minute` | 3 | 1 to 3 |
| `ai_cooldown_seconds` | 5 | 5 to 60 |
| `ai_duplicate_window_seconds` | 30 | 30 to 300 |
| `ai_max_input_chars` | 500 | 100 to 500 |
| `ai_max_output_tokens` | 512 | 128 to 512 |

`assistant_cloud_enabled`, `assistant_model_name` and `assistant_daily_cap` still work: the old switch keeps Gemini off, and the
stricter of the two caps applies.
