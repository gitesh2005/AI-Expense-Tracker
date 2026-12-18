# Final Phase 5 performance verification

## Hosted baseline

On December 18, 2026 UTC the existing Free Render service ran backend `ea087006f6b6d2eeb7727b6915f8446e4485365e` on deploy `dep-dcif7mkipgvc738th1h0`. MongoDB was the existing Free Atlas staging cluster. All requests used synthetic accounts. The load test used ordinary authenticated ledger reads, archives and continuation pages, at most eight accounts, one in-flight request per account, and approximately one request per second per account. One owner had 1,001 rows and seven had one each. The harness stops adding requests once three failures are seen. This is a short client-observed staging baseline. Network latency is included. [Render Free service limits](https://render.com/docs/free)

| Concurrent sessions | Requests | Observed requests/s | Mean | P95 | P99 | Errors |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 20 | 0.96 | 510 ms | 970 ms | 1,202 ms | 0 |
| 3 | 72 | 2.82 | 421 ms | 960 ms | 1,777 ms | 0 |
| 8 | 16 before stopping | 6.46 during 2.48 s | 653 ms | 1,263 ms | 1,263 ms | 3 of 16, all HTTP 500 |

Three concurrent sessions completed this workload without errors. The eight-session sample established a failure condition and its measured burst throughput has no sustained-capacity meaning. The reported percentiles are nearest-rank values from small samples. At one session the dense first page averaged 879 ms and its continuation averaged 397 ms, five samples each. Measured resume-to-healthy time from the first probe was 99.6 seconds, with five earlier probe timeouts and a 4.4-second first healthy request. This records a manual resume from suspension. Idle spin-up with a fully cold service and a long soak remain unmeasured.

- **Compute and memory.** Render 30-second samples during the API window reached 0.0891 vCPU against a 0.15 vCPU limit, or 59.4%. Sampled service memory reached 252.3 MiB against 512 MiB, or 49.3%. Fine-grained spikes may fall between samples. The export interval showed sampled CPU up to 0.0081 vCPU and RAM up to 236.8 MiB. The export samples do not establish peak XLSX allocations.
- **MongoDB.** Atlas executionStats on the synthetic owner used `owner_expense_date_id_idx` for the first sorted page and the full projection. The first-page query examined 101 keys and 101 documents and reported 0 ms at the server's resolution. The summary projection examined 1,001 keys and 1,001 documents in 2 ms. These measurements exclude network, authentication, mapping and response encoding. Atlas per-node CPU, memory, pool queue and I/O saturation were not established. The benchmark did not exhaust connection capacity.
- **Exports.** The existing XLSX path returned HTTP 200 and 24,924 bytes in 26.144 seconds for the first 1,001-row export and 14.185 and 14.279 seconds for two simultaneous exports. The first response approached the client's 30-second timeout. The implementation held worksheet rows in memory and computed all five column widths by traversing the sheet.

## Local candidate and pending hosted comparison

- The HTTP 500 burst aligned with the authenticated session touch interval. The touch query combined a valid-idle predicate and equality on the previously read deadline using repeated field criteria, which Spring Data rejects. The candidate uses explicit conjunction and retains both checks. The regression ages only an isolated test session and verifies an authenticated request succeeds and advances its deadline.
- The owner-scoped totals use the same snapshot and BigDecimal arithmetic. A narrow native cursor avoids materializing each expense entity and fetches up to 512 projected rows per batch. The owner/date/ID index and the frontend pagination and rendering contract remain unchanged. The first page still performs a full owner scan for exact totals.
- XLSX generates rows through a 100-row deferred workbook, keeps fixed readable column widths, and keeps final archive, export, and spreadsheet-injection semantics. The completed ZIP is still buffered for a reliable HTTP error before any bytes are sent. The deferred POI API is marked beta and must be revalidated on POI upgrades. [Apache POI deferred workbook](https://poi.apache.org/apidocs/dev/org/apache/poi/xssf/streaming/DeferredSXSSFWorkbook.html)
- Protected responses are still no-store and there is no shared cache of financial data. Stateless access JWTs use MongoDB-backed sessions and optional shared auth quotas. AI and bulk budgets remain process-local, so the measured single-instance performance cannot be multiplied to predict horizontal capacity. Groq load, success, quotas and latency remain unverified because there is no approved staging key. Receipt processing retains payload, dimension, output subsampling, provider deadline, and concurrency controls. Prior staging fallback evidence is reused. The frontend source was unchanged in this checkpoint. Its prior production entry bundle was about 649 kB minified and 199 kB gzip, with bundle optimization deferred behind the measured backend issues.

All 102 backend tests passed, including the new activity regression and a 1,002-row XLSX exact-total regression. Maven packaging and the local Docker image build passed. [Test report](SECURITY_TEST_REPORT.md#final-phase-5-candidate-verification)

## Resume

Both Phase 4 evidence commits and CI runs were verified before this work. The baseline pair was the only hosted version tested. Staging Render was suspended again after measurement. Keep the existing staged synthetic fixtures for the controlled before-and-after comparison. The ignored local harness at `target/final-phase5-benchmark.mjs` and JSON reports under `target/phase5-*` contain sample timings and status counts. They do not store passwords or JWTs. Fixtures and temporary files are separate from application commits.

Manually push the reviewed backend candidate to `security/backend-hardening`. Verify the exact hosted CI workflow. On the approved Free staging pair, deploy only the backend candidate, reuse the 1,001-row fixture, and rerun the same 1, 3 and 8 concurrent workload, recording results past the idle touch interval. Repeat one sequential and two concurrent 1,001-row exports, and verify exact totals, a safe cell representation and a healthy ledger afterwards. Compare latency, throughput, errors and resource samples with this baseline. Then suspend staging again. Request Phase 6 approval only after the candidate result is recorded.

Live Groq success, alert delivery and log retention, and the two-version rollback rehearsal remain mandatory production release gates. Neither production branch or deployment was changed for Phase 5.

## Hosted candidate comparison

The exact backend candidate `72e2b2f32eaf3283230e5785563b36e7b80fc2b3` passed GitHub CI and was deployed only to existing Free Render staging as `dep-dcifq161egvs73bj762g`. The same harness, concurrency ladder, pacing, and 1,001-row fixture were reused. The initial ledger returned the exact 10.01 total. The eight-session interval lasted 32.29 seconds and continued beyond the original session activity touch interval. [Candidate CI](https://github.com/gitesh2005/AI-Expense-Tracker/actions/runs/50265914352)

| Concurrent sessions | Requests | Observed requests/s | Mean | P95 | P99 | Errors |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 20 | 0.97 | 485 ms | 772 ms | 993 ms | 0 |
| 3 | 72 | 2.57 | 584 ms | 765 ms | 4,095 ms | 0 |
| 8 | 240 | 7.43 | 498 ms | 839 ms | 1,437 ms | 0 |

The three-session mean and P99 were higher than baseline, despite a lower P95. The one-session dense first page averaged 755 ms, down from 879 ms across five samples per version. Eight concurrent sessions passed this workload. Capacity at higher concurrency and sustained capacity remain unmeasured. Render's 30-second samples peaked at 0.1214 of 0.15 vCPU and about 205.2 of 512 MiB RAM across the candidate run. The baseline Atlas plan remains the verified database evidence.

The sequential 1,001-row XLSX download took 13.686 seconds and the two parallel downloads took 2.999 and 2.600 seconds. All returned 200, compared with 26.144 seconds sequential and 14.185 and 14.279 seconds in parallel for the baseline. The comparison is from one run per version and includes staging variability. Exact spreadsheet content is covered by the candidate's CI and the prior hosted financial correctness evidence. Staging Render was suspended again. Production main and both published deployment IDs were verified unchanged.
