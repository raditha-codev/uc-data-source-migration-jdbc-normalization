# Data Quality Report — Legacy Loan Data Warehouse

This document describes how legacy `CDW_*` data reaches the API, the validation rules run against it
before migration to the normalized schema, how records are scored, and what the rules find in the
seed data (`src/main/resources/data-legacy.sql`).

The live report is served by `GET /api/data-quality/report`.

## 1. Data flow

```
schema-legacy.sql / data-legacy.sql  (H2, every column VARCHAR)
        │
        ▼
CDW_BORR_MSTR   CDW_LN_PROD   CDW_LN_ACCT   CDW_PMT_HIST
        │  JPA entities: LegacyBorrower, LegacyLoanProduct, LegacyLoanAccount, LegacyPayment
        ▼
Legacy*Repository (Spring Data JPA)
        │
        ├──► LoanService ── parse amounts (strip commas), MM/DD/YYYY dates, expand codes
        │        │          (ACT→Active, SFR→Single Family Residence, REG→Regular, PST→Posted …)
        │        ▼
        │    BorrowerDto / LoanSummaryDto / PaymentDto ──► BorrowerController, LoanController, PaymentController
        │
        └──► validation/* validators ──► DataQualityReportService ──► DataQualityController
                                                                       GET /api/data-quality/report
```

| Endpoint | Response | Notes |
|---|---|---|
| `GET /api/loans` | `LoanSummaryDto[]` | |
| `GET /api/loans/{id}` | `LoanSummaryDto` | 404 + error body for unknown IDs |
| `GET /api/borrowers` | `BorrowerDto[]` | `loans` is serialized as `null` (not omitted) |
| `GET /api/borrowers/{id}` | `BorrowerDto` with `loans[]` | 404 + error body for unknown IDs |
| `GET /api/payments/loan/{loanId}` | `PaymentDto[]` | Payments are looked up by `LN_ACCT_NBR` only; the loan table is not checked. A loan ID with no payment rows → `200 []`, and orphan payments for an ID missing from `CDW_LN_ACCT` are still returned |
| `GET /api/loans/{id}/payments` | `PagedResponse<PaymentDto>` (`content`, `page`, `size`, `totalElements`, `totalPages`) | Checks the loan exists in `CDW_LN_ACCT` (404 otherwise). Filters `fromDate`/`toDate` (inclusive ISO dates), `type` (code or name); `page`/`size` (default 0/20, max size 100). Sorted by parsed `PMT_DT` descending; rows with unparseable dates sort last and are excluded when a date filter is set. Bad parameters → 400 + error body |
| `GET /api/data-quality/report` | `DataQualityReport` | |

404 / 400 error body (`ErrorResponse`):

```json
{"status":404,"error":"Not Found","message":"Borrower not found: B-99999","path":"/api/borrowers/B-99999"}
```

`ApiContractTest` pins these shapes, the JSON types, and null-field serialization.

### Column mappings → rules

The rules come from `data/mappings/column_mappings.md`. Every legacy column whose transformation is
something other than "Direct copy" gets a parse check, so the migration cast cannot fail:

| Mapping transformation | Validation rule |
|---|---|
| Parse MM/DD/YYYY → DATE / TIMESTAMP | `INVALID_DATE` (strict, rejects impossible dates) |
| Remove commas, parse → DECIMAL(p,s) | `INVALID_AMOUNT`, plus `INVALID_DECIMAL` if the value exceeds the target precision/scale (amounts DECIMAL(12,2) or (10,2), `LN_INT_RT` (5,3), `LN_LTV_PCT` (5,2)) |
| Parse string → INTEGER | `INVALID_INTEGER` / `INVALID_CREDIT_SCORE` / `INVALID_TERM` |
| Expand status/type codes | `INVALID_CODE` (domain), `NON_CANONICAL_CODE` (only matches after trim/uppercase) |
| Lookup FK by legacy key (`borrower_id`, `product_id`, `loan_account_id`) | `ORPHAN_BORROWER`, `ORPHAN_PRODUCT`, `ORPHAN_LOAN`, `ORPHAN_BORROWER_VIA_LOAN` |
| Denormalized columns dropped (`BORR_FST_NM`, `BORR_LST_NM`, `BORR_SSN_LST4` on loans) | `DENORMALIZED_NAME_MISMATCH`, `SSN_LAST4_MATCHES_PHONE` |
| `BORR_SSN_ENCR` "re-encrypt recommended" | `PLACEHOLDER_SSN` |
| `PROD_EXP_DT` → DATE | `SENTINEL_EXPIRATION_DATE` (migrate `12/31/9999` as NULL) |

## 2. Validation engine

Package `com.workshop.loanservice.validation`:

| Type | Role |
|---|---|
| `ValidationRule` | One per table: `table()` and `validate()` → `TableValidationResult` (record keys + violations) |
| `ValidationViolation` | `(table, recordId, rule, message, severity)` |
| `Severity` | `ERROR`, `WARNING`, `INFO` |
| `FieldChecks` | Shared parsing primitives (below) |
| `RecordChecker` | Per-record helper: required/optional, date, amount, integer, decimal, code-domain checks |
| `RecordKeys` | Assigns record keys; unusable IDs become `row:<n>` |

### Shared primitives (`FieldChecks`)

- **Blank:** `NULL`, `''` and whitespace-only values (`'   '`) all count as missing.
- **Amounts:** optional sign, comma grouping in groups of exactly three (`1,487.02`, `1,500,000`).
  Negative values may use `-1,000.00` or `(1,000.00)`. Malformed values are rejected:
  `1,23,456`, `12,34`, `1,,000`, `100,`, `(-5)`.
- **Dates:** strict `MM/DD/YYYY` (two-digit month and day, `ResolverStyle.STRICT`). Rejects `02/30/2025`,
  `02/29/2025`, `2/3/2025` and ISO dates. Accepts real leap days (`02/29/2024`, `02/29/2000`).
- **Codes:** compared after trim + uppercase. A value like `' act'` passes the domain check but gets a
  `NON_CANONICAL_CODE` warning. Messages always quote the raw value.
- **Decimals:** `DECIMAL(p,s)` fit is checked after removing trailing zeros, so `4.7500` fits
  `DECIMAL(5,3)` but `4.7501` and `100.000` do not.

### Record keys

The record key is the trimmed primary key. If the key is blank, or several rows share it after trimming,
each affected row is keyed `row:<n>` (1-based load order). Those rows are still validated and scored.
A `DUPLICATE_ID` error is raised on every row that shares the key.

## 3. Rule catalog

The rules shared by all tables come from `RecordChecker`:

| Rule | Severity | Trigger |
|---|---|---|
| `REQUIRED_FIELD_MISSING` | ERROR | Required column is NULL / blank |
| `OPTIONAL_FIELD_MISSING` | INFO | Optional column is NULL / blank (does not reduce the score) |
| `DUPLICATE_ID` | ERROR | Primary key not unique after trim |
| `INVALID_DATE` | ERROR | Not a valid strict MM/DD/YYYY date |
| `INVALID_AMOUNT` | ERROR | Not a parseable amount |
| `INVALID_INTEGER` | ERROR | Not an integer |
| `INVALID_DECIMAL` | ERROR | Not numeric, or exceeds the modern `DECIMAL(p,s)` precision/scale (applies to rates, LTV and every amount) |
| `INVALID_CODE` | ERROR | Normalized code not in the domain |
| `NON_CANONICAL_CODE` | WARNING | Code is valid only after trim/uppercase |

### CDW_BORR_MSTR — `BorrowerValidator`

Required: `BORR_ID, BORR_FST_NM, BORR_LST_NM, BORR_SSN_ENCR, BORR_DOB_DT, BORR_ADDR_LN1, BORR_CTY_NM, BORR_ST_CD, BORR_ZIP_CD, BORR_STAT_CD, BORR_CRET_DT`.
Optional: `BORR_MID_INIT, BORR_ADDR_LN2, BORR_PH_NBR, BORR_EMAIL_ADDR, BORR_CRDT_SCR, BORR_EMP_STAT, BORR_ANN_INCM, BORR_UPDT_DT, BORR_REC_TYP`.

| Rule | Severity | Check |
|---|---|---|
| `DUPLICATE_ID` | ERROR | `BORR_ID` unique |
| `INVALID_DATE` | ERROR | `BORR_DOB_DT`, `BORR_CRET_DT`, `BORR_UPDT_DT` |
| `INVALID_CREDIT_SCORE` | ERROR | `BORR_CRDT_SCR` is an integer in 300–850 |
| `INVALID_AMOUNT` | ERROR | `BORR_ANN_INCM` parses after comma removal |
| `NEGATIVE_AMOUNT` | WARNING | `BORR_ANN_INCM` < 0 |
| `INVALID_CODE` | ERROR | `BORR_STAT_CD` ∈ {ACT, INA} |
| `INVALID_STATE_CODE` | ERROR | `BORR_ST_CD` is 2 letters |
| `INVALID_EMAIL` | WARNING | `BORR_EMAIL_ADDR` contains `@` |
| `PLACEHOLDER_SSN` | WARNING | `BORR_SSN_ENCR` is an `ENC_XXX_*` placeholder |

### CDW_LN_PROD — `LoanProductValidator`

Required: `PROD_CD, PROD_DESC_TXT, PROD_TYP_CD, PROD_TERM_MOS, PROD_RT_TYP, PROD_STAT_CD, PROD_EFF_DT`.
Optional: `PROD_MIN_AMT, PROD_MAX_AMT, PROD_EXP_DT`.

| Rule | Severity | Check |
|---|---|---|
| `REQUIRED_FIELD_MISSING` / `DUPLICATE_ID` | ERROR | `PROD_CD` non-blank and unique |
| `INVALID_TERM` | ERROR | `PROD_TERM_MOS` > 0 |
| `MIN_EXCEEDS_MAX` | ERROR | `PROD_MIN_AMT` ≤ `PROD_MAX_AMT` |
| `INVALID_CODE` | ERROR | `PROD_STAT_CD` ∈ {ACT, INA} |
| `EFFECTIVE_AFTER_EXPIRATION` | ERROR | `PROD_EFF_DT` ≤ `PROD_EXP_DT` |
| `SENTINEL_EXPIRATION_DATE` | INFO | `PROD_EXP_DT` is an open-ended sentinel (`12/31/9999`, any year-9999 date, `99/99/9999`). It is valid and should be migrated as NULL |

### CDW_LN_ACCT — `LoanAccountValidator`

Required: `LN_ACCT_NBR, BORR_ID, PROD_CD, LN_ORIG_AMT, LN_CURR_BAL, LN_INT_RT, LN_TERM_MOS, LN_PMT_AMT, LN_ORIG_DT, LN_MAT_DT, LN_STAT_CD`.
All other columns are optional.

| Rule | Severity | Check |
|---|---|---|
| `DUPLICATE_ID` | ERROR | `LN_ACCT_NBR` unique |
| `INVALID_DATE` | ERROR | Orig, maturity, first/next payment, created/updated dates |
| `INVALID_AMOUNT` | ERROR | Orig amount, current balance, payment, escrow balance, appraised value |
| `INVALID_DECIMAL` | ERROR | `LN_INT_RT` fits `DECIMAL(5,3)`; `LN_LTV_PCT` fits `DECIMAL(5,2)` |
| `INVALID_INTEGER` | ERROR | `LN_TERM_MOS`, `LN_DLQ_DAYS` |
| `INVALID_CODE` | ERROR | `LN_STAT_CD` ∈ {ACT, CLO, DFT, FRB}; `PROP_TYP_CD` ∈ {SFR, CND, MFR, TWN} |
| `ORPHAN_BORROWER` | ERROR | `BORR_ID` exists in `CDW_BORR_MSTR` |
| `ORPHAN_PRODUCT` | ERROR | `PROD_CD` exists in `CDW_LN_PROD` |
| `MATURITY_NOT_AFTER_ORIGINATION` | ERROR | `LN_MAT_DT` > `LN_ORIG_DT` |
| `NEGATIVE_BALANCE` | ERROR | `LN_CURR_BAL` ≥ 0 |
| `BALANCE_EXCEEDS_ORIGINAL` | WARNING | `LN_CURR_BAL` ≤ `LN_ORIG_AMT` |
| `NEGATIVE_DELINQUENCY` | ERROR | `LN_DLQ_DAYS` ≥ 0 |
| `ACTIVE_BUT_DELINQUENT` | WARNING | `LN_STAT_CD` = ACT with `LN_DLQ_DAYS` > 0 |
| `ESCROW_WITHOUT_ESCROW_PAYMENTS` | WARNING | `LN_ESCROW_BAL` > 0 but no payment for the loan has escrow > 0 |
| `DENORMALIZED_NAME_MISMATCH` | WARNING | Embedded `BORR_FST_NM` / `BORR_LST_NM` ≠ borrower master (case-insensitive, trimmed) |
| `SSN_LAST4_MATCHES_PHONE` | WARNING | `BORR_SSN_LST4` equals the last 4 digits of the borrower's phone (synthetic/derived SSN data). The message does not include either value |

### CDW_PMT_HIST — `PaymentValidator`

Required: `PMT_SEQ_NBR, LN_ACCT_NBR, PMT_DT, PMT_AMT, PMT_TYP_CD, PMT_STAT_CD`.
Optional: component amounts, late fee, received/processed/created/updated dates.

| Rule | Severity | Check |
|---|---|---|
| `DUPLICATE_ID` | ERROR | `PMT_SEQ_NBR` unique |
| `INVALID_DATE` / `INVALID_AMOUNT` | ERROR | All date and amount columns |
| `INVALID_CODE` | ERROR | `PMT_TYP_CD` ∈ {REG, EXT, PRT, PRE}; `PMT_STAT_CD` ∈ {PST, REV, NSF, PND} |
| `ORPHAN_LOAN` | ERROR | `LN_ACCT_NBR` exists in `CDW_LN_ACCT` |
| `ORPHAN_BORROWER_VIA_LOAN` | ERROR | Two-hop check: the payment's loan's `BORR_ID` exists in `CDW_BORR_MSTR` |
| `COMPONENT_SUM_MISMATCH` | ERROR | principal + interest + escrow + late fee ≠ `PMT_AMT` (tolerance 0.01) |
| `LATE_FEE_NOT_IN_TOTAL` | WARNING | Components match `PMT_AMT` only if the late fee is excluded |
| `RECEIVED_BEFORE_PAYMENT_DATE` | INFO | `PMT_RECV_DT` < `PMT_DT` (early payment, flagged but not penalized) |
| `LATE_FEE_ASSESSED` | INFO | Received after the 15-day grace period, with a late fee |
| `LATE_FEE_WITHOUT_LATE_RECEIPT` | WARNING | Late fee charged but received within grace |
| `LATE_RECEIPT_WITHOUT_FEE` | WARNING | Received after grace but no late fee |
| `NEGATIVE_AMOUNT` | WARNING | Negative amount in any amount column, unless `PMT_STAT_CD` = REV (reversal) |

## 4. Scoring methodology

Implemented in `DataQualityReportService` and tested in `DataQualityReportServiceTest`.

**Per-record score (0–100):**

```
score = max(0, 100 − errorPenalty − warningPenalty)
errorPenalty   = 0                         if errors = 0
               = 50 + 25 × (errors − 1)    otherwise
warningPenalty = min(10 × warnings, 40)
INFO           = 0
```

| Record has | Score |
|---|---|
| No violations, or only INFO | 100 |
| 1 / 2 / ≥4 warnings | 90 / 80 / 60 |
| 1 error | 50 |
| 1 error + any warnings | 40 … 10 |
| 2 errors | 25 (before warnings) |
| ≥3 errors | 0 |

**Required vs optional weighting.** A missing required field is an `ERROR`. A missing optional field
(for example `BORR_ADDR_LN2` or `BORR_MID_INIT`) is `INFO` and has zero weight. So:

- A record missing only optional fields scores **100**.
- A record with any error, such as a missing required field, scores **≤ 50**.
- A record with only warnings scores **≥ 60**.

Warnings are capped so that any number of warnings ranks above a single error.

**Aggregation.**

- Table score = mean of its record scores.
- Overall score = mean over all records in all tables, so each record counts equally.
- Violations keyed to a record ID the table did not list (for example `row:<n>`) are scored as their own records.
- An empty table reports `recordCount 0`, `score 100.0` and zero counts. It does not lower the overall score.
- A report with no records reports `overallScore 100.0`. NaN is never produced.
- Scores are rounded to 2 decimal places.

## 5. Findings from the seed data

Live run of `GET /api/data-quality/report` against the seed data:

| Table | Records | Score | Errors | Warnings | Info |
|---|---|---|---|---|---|
| CDW_BORR_MSTR | 5 | 90.0 | 0 | 5 | 4 |
| CDW_LN_PROD | 5 | 100.0 | 0 | 0 | 0 |
| CDW_LN_ACCT | 5 | 82.0 | 0 | 9 | 0 |
| CDW_PMT_HIST | 10 | 89.0 | 2 | 1 | 9 |
| **Overall** | **25** | **90.0** | **2** | **15** | **13** |

### Findings

1. **Null middle initial.** `B-10005` (Robert Williams) has `BORR_MID_INIT = NULL` (`OPTIONAL_FIELD_MISSING`, INFO).
   `LoanService` handles this: the full name is "Robert Williams" with no stray period.
   `BORR_ADDR_LN2` is also NULL for B-10002, B-10003 and B-10005 (INFO).
2. **Comma-formatted amounts.** Every amount is stored as formatted text (`'92,500'`, `'1,487.02'`,
   `'1,500,000'`). All values parse under the strict grouping rules, so there are no `INVALID_AMOUNT`
   findings. Migration still must strip commas before casting to `DECIMAL`.
3. **ACT / delinquency contradiction.** `LN-2018-00089` has `LN_STAT_CD = 'ACT'` and `LN_DLQ_DAYS = 15`
   (`ACTIVE_BUT_DELINQUENT`, WARNING). The normalized schema needs a rule for this: either a delinquent
   status or a separate delinquency attribute.
4. **Escrow mismatch.** `LN-2018-00089` (2,100.00), `LN-2021-00567` (6,750.00) and `LN-2017-00034`
   (1,890.45) have positive escrow balances, but every payment on them has `PMT_ESCROW_AMT = 0.00`
   (`ESCROW_WITHOUT_ESCROW_PAYMENTS`, WARNING). `LN-2019-00142` and `LN-2020-00398` do pay escrow.
5. **Late fee on PMT-2025110003.** The payment was received 11/18/2025 for an 11/01/2025 due date (17 days,
   past the 15-day grace period) with a 47.50 late fee (`LATE_FEE_ASSESSED`, INFO). The fee is **not**
   included in `PMT_AMT` (295.82 + 781.23 = 1,077.05, `LATE_FEE_NOT_IN_TOTAL`, WARNING), so
   `PaymentDto.totalAmount` understates the cash received.
6. **Component-sum mismatch on LN-2019-00142.** `PMT-2025120001` and `PMT-2025110001`: principal + interest
   + escrow = 1,887.02, but `PMT_AMT` = 1,487.02 (difference exactly 400.00) (`COMPONENT_SUM_MISMATCH`, ERROR).
   `PMT_AMT` equals the loan's scheduled `LN_PMT_AMT` (1,487.02), but the components do not reconcile
   to it, even with escrow excluded (principal + interest = 1,531.47). Either a component or the total
   is miskeyed. These are the only ERRORs in the seed data.
7. **Placeholder SSNs.** Every `BORR_SSN_ENCR` is `ENC_XXX_001` … `ENC_XXX_005` (`PLACEHOLDER_SSN`, WARNING).
   This is masked test data, not real ciphertext. The migration must not treat it as decryptable.
8. **SSN last-4 matches phone last-4.** For all 5 loans, `BORR_SSN_LST4` equals the last 4 digits of the
   borrower's `BORR_PH_NBR` (e.g. `0142` / `217-555-0142`) (`SSN_LAST4_MATCHES_PHONE`, WARNING). The SSN
   fragments are derived test values and cannot be used for identity matching.
9. **Denormalized borrower fields.** `CDW_LN_ACCT` embeds `BORR_FST_NM`, `BORR_LST_NM` and `BORR_SSN_LST4`
   copied from `CDW_BORR_MSTR`. All embedded names currently match the master (no
   `DENORMALIZED_NAME_MISMATCH`). The normalized schema should drop these columns and join through
   `BORR_ID` instead.
10. **Early receipts.** 8 payments were received 1–2 days before `PMT_DT` (`RECEIVED_BEFORE_PAYMENT_DATE`, INFO).
    This is plausible early payment and is not penalized.
11. **Products are clean.** All 5 products pass every rule, and every `PROD_EXP_DT` is a real date.
    Referential integrity is intact: no orphan borrowers, products, loans or two-hop orphans.

## 6. Running

```bash
./mvnw test                                   # 78 tests
./mvnw spring-boot:run
curl -s localhost:8080/api/data-quality/report | jq '.overallScore, .violationCounts'
```
