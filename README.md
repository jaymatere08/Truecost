# TrueCost AI

An AI auditor for hidden charges in Indian loan agreements, Key Facts Statements (KFS) and credit card terms.

Lenders advertise "12% interest" while the real annual cost (APR) is often 18–25% once processing fees, bundled
insurance and other charges are counted. RBI now requires a KFS with the true APR, but many lenders, digital
lending apps in particular, still bury or miscalculate it. TrueCost reads the document, recomputes the APR from the
borrower's actual cash flows, checks the terms against RBI rules, and explains the result in plain language:

> You'll pay ₹18,135 more than the advertised 15.00% interest suggests (true APR 23.56%), mainly due to loan
> protection plan (₹11,055).

Then you can ask follow-up questions such as "What if I close the loan after 1 year?" and get exact answers.

## How it works

```
upload (PDF / photo / text)
   │
   ├─ PDFBox text layer ──────────────┐
   └─ scanned? → Claude vision transcription
                                      ▼
                          PII masker (local regex)          names, PAN, Aadhaar, phone, email, accounts
                                      ▼
                   Claude structured output → LoanTerms     facts only, no arithmetic
                                      ▼
              LoanCostEngine (Java) → APR, EMI, total cost  IRR on real cash flows
                                      ▼
            ComplianceChecker (Java) → findings + RBI rule  deterministic, every finding cites a rule
                                      ▼
            Explainer: Java headline + Claude explanation   numbers checked against the computed facts
                                      ▼
   chat: Claude agent ⇄ tools (foreclosure, what-if, schedule, RBI search over pgvector), streamed over SSE
```

| AI concept | Where | Why it is needed |
|---|---|---|
| Multimodal extraction | [TermsExtractor.transcribe](src/main/java/com/truecost/llm/TermsExtractor.java), [DocumentTextExtractor](src/main/java/com/truecost/ingest/DocumentTextExtractor.java) | Many agreements are scans or phone photos. PDFs with no text layer are rendered to images and transcribed. |
| Structured output | [LoanTerms](src/main/java/com/truecost/model/LoanTerms.java), [TermsExtractor.extract](src/main/java/com/truecost/llm/TermsExtractor.java) | Fees and rates must be exact typed fields (with charge timing: deducted, financed, recurring, contingent) for the calculation. |
| Tool calling | [AgentTools](src/main/java/com/truecost/llm/AgentTools.java) | APR is an IRR; LLMs get it wrong. The model calls Java for APR, EMI schedules, foreclosure cost and what-if scenarios. |
| RAG with citations | [RuleSearchService](src/main/java/com/truecost/rules/RuleSearchService.java), [rule corpus](src/main/resources/rbi/) | Answers about RBI rules come from retrieved passages with their circular, reference number and date, not from the model's memory. |
| AI agent | [ChatAgent](src/main/java/com/truecost/llm/ChatAgent.java) | For "what if" questions the model decides which calculations to run and which rules to look up, in a tool-use loop. |
| Guardrails | [PiiMasker](src/main/java/com/truecost/guard/PiiMasker.java), [AdviceGuard](src/main/java/com/truecost/guard/AdviceGuard.java), [Explainer](src/main/java/com/truecost/llm/Explainer.java) | Personal identifiers are masked before any text reaches the model. Requests for a recommendation get facts, not advice. An explanation containing a number that was not computed is discarded. |
| Evals | [eval/](eval/), [CalculationEvalTest](src/test/java/com/truecost/eval/CalculationEvalTest.java), [ExtractionEvalIT](src/test/java/com/truecost/eval/ExtractionEvalIT.java) | 10 fictional documents with planted hidden charges and independently computed APRs. |
| Streaming chat | [ChatController](src/main/java/com/truecost/web/ChatController.java), [app.js](src/main/resources/static/app.js) | Answers stream token by token over server-sent events, with a line showing which calculation is running. |

Design choices worth knowing:

- **The LLM never decides a number or a rule violation.** It extracts facts. The APR, the itemised extra cost and every
  RBI finding are computed in plain Java and unit-tested. The model explains and answers questions, using tools.
- **Spring AI for RAG, the Anthropic Java SDK for Claude.** Spring AI provides the pgvector store and a local ONNX
  embedding model (all-MiniLM-L6-v2, so no embedding API key is needed). Claude is called through the official
  `anthropic-java` SDK, which gives typed structured output, streaming tool use and mid-conversation system messages.
- **APR definition.** `trueAprPercent` is the monthly IRR of the borrower's cash flows × 12, the annualised rate the
  KFS calls APR. The compounded figure, (1 + IRR)¹² − 1, is reported as `effectiveAnnualPercent`. Contingent charges
  (late fees, bounce charges, foreclosure) are excluded from the APR, as in the KFS.
- **The extra cost always adds up.** Every rupee of `extraCost` is assigned to an item: a deducted fee, a financed
  charge plus the interest on it, recurring fees, the flat-rate method, or an EMI that doesn't match the stated rate.
  A test checks the items sum to the total.

## RBI checks

| Code | Rule | Check |
|---|---|---|
| `KFS_MISSING` | KFS-1 | Loan document without a Key Facts Statement |
| `APR_NOT_STATED` | KFS-2 | KFS gives the interest rate but no APR |
| `APR_UNDERSTATED` | KFS-2 / KFS-3 | Stated APR more than 0.25 pp below the computed APR (KFS-3 when insurance was left out) |
| `CHARGE_OUTSIDE_KFS` | KFS-4 | A charge appears in the fine print but not in the KFS |
| `COOLING_OFF_MISSING` / `_TOO_SHORT` | DL-2 | Digital loan with no cooling-off period, or less than 3 days |
| `LSP_FEE_ON_BORROWER` | DL-3 | Platform or convenience fee charged to the borrower on a digital loan |
| `FORECLOSURE_ON_FLOATING` | FC-1 | Foreclosure charge on a floating-rate loan to an individual |
| `PENAL_INTEREST` | PC-1 | Penalty added to the interest rate or compounded |
| `ZERO_COST_NOT_ZERO` | ZE-1 | "No-cost EMI" whose fees give it a positive APR |
| `INSURANCE_FINANCED` | KFS-3 | Insurance premium added to the loan (information) |
| `EMI_MISMATCH` | — | Stated EMI doesn't match the stated rate |
| `CARD_*` | CC-1 … CC-4 | Credit card: revolving cost, capitalised charges, no-cost EMI with fee |

The rule texts in [src/main/resources/rbi](src/main/resources/rbi/) are **plain-language summaries written for this
project, not the official text**. Each names its circular, reference number and date. Check them against the
circulars on rbi.org.in before relying on them, and put the official PDFs in [rules/](rules/) so the chat can retrieve
and quote the real text (they are indexed at startup with page numbers).

## Evals

The [eval set](eval/cases/) has 10 fictional documents, each with planted problems: a digital loan whose stated APR
leaves out a financed insurance plan, a floating-rate home loan with a foreclosure charge, a "no cost EMI" with a
processing fee, a 9.5% flat-rate two-wheeler loan, a 3-month app loan with a 1-day cooling-off period, a credit card
MITC, a clean bank loan as a control, and more. All lender and person names are invented.

For each document, [cases.mjs](eval/tools/cases.mjs) holds hand-written ground-truth terms and the RBI findings
it should produce. [independent-apr.mjs](eval/tools/independent-apr.mjs) is a separate JavaScript implementation
of the APR maths (direct cash flows, bisection IRR, no shared code with the Java engine) that writes the expected
APR, EMI and extra cost to `eval/cases/*.expected.json`.

Two evals use them:

1. **Calculation eval** (`CalculationEvalTest`, runs with `mvn test`, no API calls). Given the correct terms, the Java
   engine must match the independent APR to 0.01 pp, the extra cost to ₹1, and raise exactly the expected findings.
   Current result: **10/10 documents**.
2. **Extraction eval** (`ExtractionEvalIT`, calls Claude once per document). Masks each document, extracts terms with
   Claude, then scores 16 fields per document, the resulting APR (within 0.1 pp) and the RBI findings
   (exact match, precision, recall). Writes `eval/results/latest.md`.

```powershell
$env:TRUECOST_LLM_EVAL = "true"; .\mvnw.cmd test -Dtest=ExtractionEvalIT
```

## Running it

You need Docker, and Claude API credentials.

```powershell
$env:ANTHROPIC_API_KEY = "<your key>"
docker compose up --build
```

Open http://localhost:8080 and upload one of the files in [eval/cases](eval/cases/) (the app accepts `.txt` as well
as PDFs and images). The first start downloads the embedding model (about 90 MB) and caches it in a volume.

For local development, run only the database in Docker and the app with Maven (Java 21):

```powershell
docker compose up -d db
```

```powershell
.\mvnw.cmd spring-boot:run
```

Locally the app also picks up credentials from the Anthropic CLI:
`ant auth login   # or set ANTHROPIC_API_KEY, ant CLI: https://platform.claude.com/docs/en/cli-sdks-libraries/cli/quickstart`.

Configuration (environment variables):

| Variable | Default | |
|---|---|---|
| `ANTHROPIC_API_KEY` | | Claude API key (or an `ant auth login` profile locally) |
| `TRUECOST_MODEL` | `claude-opus-5-6` | Any current Claude model id. Claude Opus 5.6 requires 30-day data retention; under zero data retention use `claude-opus-5-5`. |
| `TRUECOST_CHAT_EFFORT` | `medium` | Effort for the chat agent: `low` … `max` |
| `TRUECOST_RULES_DIR` | | Folder of official RBI PDFs to index |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | local `truecost` database | PostgreSQL with pgvector |

## API

| Method | Path | |
|---|---|---|
| `POST` | `/api/audits` | multipart `file`: audit a PDF, image or text document |
| `POST` | `/api/audits/terms?explain=false` | audit `LoanTerms` JSON directly, without extraction (no API call unless `explain=true`) |
| `GET` | `/api/audits/{id}` | a stored report |
| `GET` | `/api/audits/{id}/foreclosure?monthsPaid=12` | foreclosure cost |
| `POST` | `/api/audits/{id}/chat` | `{"message": "..."}`, answer streamed as server-sent events: `delta`, `tool`, `done`, `error` |
| `DELETE` | `/api/audits/{id}/chat` | reset the conversation |

## Limits

- The bundled RBI texts are summaries (see above). TrueCost states facts and flags likely problems; it is not legal or
  financial advice, and it never recommends taking or rejecting a loan.
- Scanned documents and photos are sent to Claude as images for transcription. Claude is told to replace personal
  details while transcribing and the local masker runs on its output, but the images themselves leave the machine.
  Text and digital PDFs are masked before anything is sent.
- The masker is pattern-based. It catches labelled names and standard Indian identifier formats; an unlabelled name in
  free text can get through.
- Outstanding principal for foreclosure uses the contract's implied reducing-balance rate. Some lenders settle flat-rate
  loans by other methods and will quote a different figure.
- Credit cards are treated as revolving credit: TrueCost reports the annualised and compounded rates and the regular
  fees, not a repayment schedule.
- Chat history is kept in memory and is lost on restart.
- The Claude calls handle a `refusal` stop reason with a plain message rather than retrying on a fallback model.

## Tests

```powershell
.\mvnw.cmd test
```

28 tests: the cost engine against textbook values (EMI of ₹8,884.88 on ₹1,00,000 at 12% for a year; a 10% flat
rate ≈ 17.97% reducing), the item-sum invariant, foreclosure, the RBI checks, PII masking of every identifier planted
in the eval documents, and the calculation eval.
