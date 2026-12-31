# How well it answers: evaluation

This page explains how answer quality is measured, what the numbers are, and which settings were chosen because of them. All numbers come from tests in the repo, so anyone can run them again.

## The question set

`eval/golden-set.json` holds 65 questions about three public-domain US government PDFs in `eval/documents/`:

| Document | Pages | Questions |
|---|---|---|
| IRS Publication 15 (2027), Employer's Tax Guide | 60 | 15 |
| NIST Cybersecurity Framework 2.0 | 32 | 20 |
| FTC, Protecting Personal Information: A Guide for Business | 36 | 20 |
| None of them (unanswerable) | | 10 |

Each answerable question lists the page or pages that answer it (PDF page numbers, as citations show them). Questions come in two kinds, so the results show where search is strong and where it's weak:

- **Exact terms** (18): the question uses the document's own words, such as a form number, a rate or a named term.
- **Reworded** (37): the question says the same thing in different words, the way a user who hasn't read the document would ask.
- **Unanswerable** (10): nothing in the documents answers it ("What is the capital of Australia?", "What was the FTC's total budget in 2026?"). The right reply is "not found".

The questions were written by reading the documents, before any search tuning, and weren't changed afterwards to make a setting look better.

## Two tests

| Test | What it checks | Costs quota? | When it runs |
|---|---|---|---|
| `RetrievalEvaluationIntegrationTest` | Does search put the answering page among the 6 passages the model gets? | No (search runs locally) | Every build and every CI run (about 60 s) |
| `AnswerEvaluationIntegrationTest` | Does Gemini answer, cite the right page, stick to the passages, and decline the unanswerable? How long does it take? | Yes, about 175 Gemini calls | Only on request |

Both upload the three PDFs through the normal processing path (real PDF reading, splitting and embedding model, real Postgres + pgvector in a container) and write a Markdown report to `backend/target/evaluation/`.

### Search quality (in CI)

For each answerable question, the test runs the search and notes where the first passage from an expected page lands:

- **hit@k**: share of questions where an expected page is in the top k passages. **hit@6** matters most, because the chat model gets 6 passages.
- **MRR** (mean reciprocal rank): 1 if the right page comes first, 0.5 if second, 0.33 if third, and so on, averaged. Higher means the right passage sits nearer the top.

The build fails if the configured search mode's hit@6 drops below **80%**. So a change to splitting, the embedding model or the search query can't silently make answers worse. Each CI run keeps the report as an artifact (`retrieval-evaluation-x64`, `retrieval-evaluation-arm64`).

### Answer quality (on request)

```powershell
cd backend
$env:GEMINI_API_KEY = '<your key>'
./mvnw test -Dtest=AnswerEvaluationIntegrationTest -Ddocassist.eval.answers=true
```

Options: `-Ddocassist.eval.pause-seconds=4` (gap between calls, default 4 s, to stay under the free tier's per-minute limit) and `-Ddocassist.eval.only=irs-11,nist-20` (re-check a few questions; no pass/fail then). A full run takes about 18 minutes, most of it the pauses.

It asks every question through the same streaming path the browser uses, then measures:

- **Answered**: an answerable question got an answer, not "not found".
- **Cites an expected page**: at least one citation points to a page that answers it.
- **Supported**: every claim in the answer is backed by the passages the model was given (Spring AI's `FactCheckingEvaluator`, with Gemini as the judge).
- **Relevant**: the answer fits the question and the passages (Spring AI's `RelevancyEvaluator`, same judge).
- **Declined**: an unanswerable question got "not found".
- **Time to first text** and **time to full answer**, as the user would see them (p50 = median, p95 = all but the slowest 5%).

It fails if fewer than 80% of answers cite an expected page or fewer than 80% of unanswerable questions are declined.

## Results

Measured 31 Dec 2026 on the owner's laptop (AMD Ryzen AI 9 HX PRO 375, JDK 25), Gemini 3.5 Flash-Lite free tier, temperature 0.2.

### Search: meaning only vs meaning + keywords

| Search | Questions | hit@1 | hit@3 | hit@6 | MRR |
|---|---|---|---|---|---|
| Meaning only (vector), all | 55 | 76% | 93% | 98% | 0.84 |
| Meaning only, exact terms | 18 | 78% | 94% | 100% | 0.86 |
| Meaning only, reworded | 37 | 76% | 92% | 97% | 0.84 |
| **Hybrid, all (chosen)** | 55 | **78%** | **95%** | **98%** | **0.86** |
| Hybrid, exact terms | 18 | 83% | 100% | 100% | 0.92 |
| Hybrid, reworded | 37 | 76% | 92% | 97% | 0.84 |

**Hybrid search** runs two searches and merges them: the embedding search (passages with similar meaning) and Postgres full-text search (passages containing all the question's words, after stemming, via `plainto_tsquery('english', …)`). Each gives its top 30; they're merged by **reciprocal rank fusion**: a passage scores 1/(60 + its rank) in each list, summed. Passages near the top of either list rise; passages in both rise most.

Why hybrid was chosen: it finds the right page in the top 6 just as often, but ranks it higher, mainly for exact-term questions (hit@3 100% vs 94%, MRR 0.92 vs 0.86). Reworded questions score the same either way, so it costs nothing there. It's one extra indexed query (a GIN index on a generated `tsvector` column, Flyway `V4`), a few milliseconds.

A first version matched passages containing **any** of the question's words. It measured worse than meaning-only search (hybrid hit@6 93%, MRR 0.76): common words like "employer" matched dozens of passages and pushed good ones down. Requiring all words fixed that.

`DOCASSIST_RETRIEVAL_MODE=VECTOR` switches back to meaning-only search.

### Removing running headers and footers

PDFs repeat lines such as "Page 33 of 60" or the document title on every page. That noise ends up inside passages and blurs their meaning. Before splitting, `RepeatedLineRemover` drops a line from the first or last 4 lines of a page if the same line sits there on at least half the pages (digits ignored, so "Page 3 of 60" and "Page 41 of 60" count as the same line).

| Header/footer removal | hybrid hit@3 | hybrid hit@6 | hybrid MRR | vector hit@6 | vector MRR |
|---|---|---|---|---|---|
| Off | 91% | 96% | 0.83 | 96% | 0.82 |
| **On (chosen)** | **95%** | **98%** | **0.86** | **98%** | **0.84** |

With it off, one more question (ftc-16, "What should we do straight away if a computer is hacked?") is missed entirely. It stays on (`docassist.ingestion.remove-repeated-lines`).

### Answers

| Measure | Result |
|---|---|
| Answerable questions answered | 53 / 55 (96%) |
| Answers citing an expected page | 52 / 55 (95%) |
| Answers supported by their passages (judge) | 53 / 53 (100%) |
| Answers relevant to the question (judge) | 53 / 53 (100%) |
| Unanswerable questions declined | **10 / 10 (100%)** |

| Time (answered questions) | p50 | p95 |
|---|---|---|
| First text shown | 2.7 s | 5.3 s |
| Full answer | 2.7 s | 5.3 s |

First text and full answer are the same because Gemini 3.5 Flash-Lite "thinks" before writing and then sends a short answer in 2 to 7 pieces within a few milliseconds. Almost all the wait is Gemini; search takes tens of milliseconds.

### What still goes wrong

- **nist-04** "How does a description of where we are now differ from one of where we want to be?" The document calls these a "Current Profile" and a "Target Profile". Neither search finds those pages, so the model rightly says "not found". The question shares no words with the text and the small embedding model doesn't connect "where we are now" with "current profile". A larger embedding model might; that's a trade against memory and speed on the 2-CPU server.
- **irs-11** "If I deposit monthly, by which day must each month's taxes be deposited?" Search found the right page (33: "by the 15th day of the following month"), but the model replied "not found". The prompt tells it to decline unless the passages contain the answer, and here it was too careful. Loosening the prompt could fix this one but risks answering questions it shouldn't. With all 10 unanswerable questions declined, careful is the better side to err on.
- **nist-20** "Who is the framework mainly written for?" The model answered from pages 5–7 ("a broad audience, including executives, managers, and practitioners"), which is true, but missed page 2, which names the *primary* audience (people who develop and lead cybersecurity programs). Counted as a miss.

### Limits of these numbers

- 65 questions on 3 documents is small. One question is about 2 percentage points, so differences of a point or two aren't meaningful.
- The documents are well-formatted government PDFs. Scanned, multi-column or table-heavy documents will do worse.
- The same Gemini model writes the answers and judges them, and models tend to approve their own answers. The 100% "supported" and "relevant" scores are a sanity check (no answer was clearly made up), not proof. The page-citation and declined checks don't depend on a judge.
- Gemini answers vary a little between runs even at temperature 0.2, so answer numbers can move by a question or two.
