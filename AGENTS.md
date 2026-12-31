# Evangelizae API agent guide

This file is the canonical operating guide for coding agents working on the backend. The frontend repository has its own `AGENTS.md` file; the two are companions, not duplicates.

## Repository independence

This repository is **one of two independent deployable units**:

| Repository | Purpose | Deploy target |
|---|---|---|
| `EvangelizaeBackend` (this repo) | Serve liturgy, validate imports, store documents | Coolify Docker Compose resource (`api` + `mongo`) |
| `Evangelizae` (frontend) | Render UI, cache responses, PWA | Coolify Docker resource |

**Each repository:**
- Has its own lifecycle, CI, and deployment
- Can be deployed independently without touching the others
- Has its own test suite that must pass before deploy
- Owns its own stack file and environment variables

**The contract binds them:** `openapi/evangelizae-v1.openapi.yml` in this repo is the canonical API contract. The frontend has a mirror copy. Changing the contract requires coordinated updates across repos, but day-to-day development is independent.

**Agents working on this repo must:**
- Never assume the frontend code is in this repository
- Never modify frontend code from this repo
- Treat the OpenAPI spec as the boundary — if it doesn't change, the other repos don't need to
- Run only this repo's test suite (`./mvnw test`) to validate changes
- Deploy only this repo's compose resource to Coolify

## What this service is

Evangelizae is a free, open-source Catholic companion for everyday prayer. The backend's whole job in the MVP is narrow and deliberate: hold one normalized document per liturgical day, and serve today's liturgy plus the strict seven-day window honestly to the browser.

Three rules define it:

- **Veritas** — no invented devotional content, no fabricated calendar, no silent guessing.
- **Communio** — no engagement mechanics, no streaks-for-reward, no social graph.
- **Missio** — the product should send people back into parish life, not keep them in the app.

The public read endpoints are the product surface. Everything else in this repository exists to keep those reads correct.

## Source-of-truth order

When documents disagree, use this order:

1. This `AGENTS.md` for agent behavior and decisions.
2. `openapi/evangelizae-v1.openapi.yml` for the public contract (canonical; the frontend mirror is a copy).
3. `docs/CROSS_REPO_COORDINATION.md` for rules governing changes that span multiple repos.
4. `docs/LAUNCH_PLAN_2026-09-28.md` for the current MVP launch plan, its ordering constraints, and its definition of done. `docs/IMPLEMENTATION_SUMMARY_2026-09-29.md` records what was actually built, the day shapes found, and the fidelity gaps accepted.
5. `docs/DECISIONS_LITURGIA_DIARIA_SYNC.md` for the in-process scheduled sync decisions.
6. `README.md` for local operation and production configuration.
7. Current code and tests for actual behavior.

## Orderings that can take the site down

Constraints in the launch plan are not stylistic. Reversing them causes an outage:

1. **The import request is validated in full before anything is written.** A single invalid day rejects the entire batch — the caller is responsible for never sending one.
2. **A document whose source is unknown is never served.** Missing/blank `provider`, and legacy `mongodb` labels, still return `503`. The provider gate no longer requires the literal value `CNBB`; any named provider is servable, including `LITURGIA_DIARIA` and old `CNBB` rows.
3. **A failed sync never deletes or blanks a stored day.** The scheduled sync only upserts successful fetches; upstream failures leave existing documents untouched.

## Liturgical text sourcing — decided

**Decision (project owner, 2026-09-28): the liturgical texts ingested by this pipeline are public and free for Evangelizae to redistribute. No formal license, permission request, or attribution negotiation is required.**

This closes the question left open in `README.md` ("A escolha da fonte, sua autorização de uso e o mapeamento do formato original devem ser definidos antes de habilitar produção") and in the frontend's `LITURGY_CONTENT_SOURCES.md`. Agents must not re-open it, re-litigate it, or add a license-gating step to the pipeline.

Concretely:

- **Source is the liturgia-diaria API**, `https://liturgia.up.railway.app/v3/`, consumed by the in-process scheduled sync. It aggregates the daily liturgical text from CNBB and other trusted Catholic sources. Query by explicit `dia`/`mes`/`ano`; it is the source of truth for title, color, prayers, antiphons, readings, and their texts.
- **No secondary validation source is required.** Best-effort comparison is optional; a discrepancy is a `WARNING` and never blocks ingestion or suppresses valid data.
- Scope covers the daily liturgical text served by that endpoint. It does not authorize copying the CNBB trade edition as a whole, the CNBB logo, the Edições CNBB brand, or the aggregator's branding.
- `source.provider` must still name the real provider (`LITURGIA_DIARIA` for synced days; old `CNBB` rows keep their label), and the UI must show it. **Do not claim institutional endorsement by CNBB, Edições CNBB, or the aggregator.**
- The raw upstream payload may be retained only in the separate internal snapshot collection with bounded retention (TTL or capped), never embedded in `liturgical_days` and never served.

## MVP boundary — what this backend does and does not build

The daily prayer surface reads one liturgical day; the app may also request the strict seven-day window through the week endpoint. Everything else it renders — the 73-step rosary, onboarding, the sanctuary, streak stats, reading preferences, theme, PWA/offline — is deliberately local-only and stays that way for the beta.

Shipped in the MVP:

- `GET /api/v1/liturgy/today` with `X-Timezone` + `Accept-Language` headers (deprecated `?timezone=&locale=` query fallback retained until the frontend migrates) — the single-day public product endpoint.
- `GET /api/v1/liturgy/week` with the same headers/fallback — a strict seven-day read model (`today..today+6` in the requested zone) over the same stored documents.
- `GET /api/v1/health` — public liveness.
- In-process scheduled sync against the liturgia-diaria v3 API.

`DailyLiturgy` may include an optional `reflection`, attached read-only from the
reflections collection on the public response. There is no admin endpoint for it
in this stage (admin/auth arrives with accounts); reflection text remains
human-supplied and agents must not generate devotional content for it.

**Cycle 1 — Accounts & Sync was opened by the product owner on 2026-11-26.** The canonical contract now describes the Cycle 1A auth surface (`openapi/evangelizae-v1.openapi.yml`, version `1.1.0-cycle1`); those endpoints are **contract-only until implemented**. Cycle 1A does not change `DailyLiturgy`; the frontend mirror must be updated in the frontend repo by its own agents — never from this repo. In-process liturgy sync is now authorized (replacing the external scraper and cron).

Authorized for Cycle 1A (auth foundation, implementation still pending):

- `POST /api/v1/auth/register`, `/auth/login`, `/auth/refresh`, `/auth/logout`.
- `GET` and `PATCH /api/v1/users/me`.

**Not authorized yet.** Keep these out until their slice is explicitly opened:

- Password reset, email verification, prayer check-in, prayer history, prayer stats, cross-device sync, the Zustand migration endpoint, server-side preferences, spiritual plans.
- Intentions, the prayer wall, moderation, comments, social following, feeds, metrics.
- Bible search, catechism, saints, global search.
- Parishes, mass schedules, events, geolocation.
- Theological AI, RAG, vector search.
- Push notifications and subscriptions.
- Redis, message queues, worker frameworks, import version history, database migration frameworks, generated API clients.

The frontend already redirects its placeholder routes (`/pt/ai`, `/pt/intentions`, `/pt/profile`) to the roadmap instead of simulating those features. Leave them that way.

## Non-negotiables

- **Never present stale, cached, sample, or inferred content as today's liturgy.** `503 LITURGY_UNAVAILABLE` is the correct answer for a day that has not been imported. Never serve yesterday's document as today, and never fill a missing day from a neighbouring date because the upstream returned 404 or failed.
- **Never manufacture prayers, biblical quotations, saint quotations, liturgical texts, doctrinal explanations, or any claim of ecclesial approval.** Fields absent from the upstream payload stay null; they are never guessed.
- **No ads, paywalls, premium tiers, leaderboards, coins, rewards, competitive streaks, or engagement traps.**
- Any change to prayer text, mystery fruit, or biblical reference requires pastoral sign-off before production.
- Secrets (`MONGODB_URI`) never enter the repository, the browser bundle, or logs.
- Internal import metadata (hashes, validation warnings, source URLs) stays internal. The public contract exposes only `DailyLiturgy`.

## Architecture rules

- Feature-first, package-by-feature, Spring MVC. No hexagonal ports/adapters, no generic repository framework, no CQRS.
- **Ingestion is an in-process scheduled sync.** The scheduler fetches the upstream API on a cron and writes normalized documents through `LiturgyService.importBatch` validation. There is no manual import endpoint. The public read paths (`/liturgy/today` and `/liturgy/week`) never call the network and there is no fetch at request time.
- The sync window is `[today, today+6]` (seven dates inclusive) computed from the injected UTC `Clock` in `America/Sao_Paulo`, not the upstream API's "today" and not `periodo`. Sync failures are isolated per date and never delete or blank a stored document.
- `GET /liturgy/week` is a strict range read over `liturgical_days` for `[today, today+6]` in the requested IANA zone. It reuses the one-document-per-date collection; it must not create a second window cache, trigger sync, or fetch missing dates on demand. A missing or unservable date makes the whole window `503`.
- One document per liturgical date, keyed by the ISO date string. Re-importing the same date replaces it. This makes ingestion idempotent without a migration engine.
- The import request is validated in full **before** any document is written. A single invalid day rejects the entire batch — the caller is responsible for never sending one.
- Current public `DailyLiturgy` may carry prayers, antiphons, and psalm refrain from the upstream payload; fields absent upstream stay null. Beta permits additive public-model changes, coordinated through the canonical OpenAPI spec.
- The served `liturgical_days` collection has **no** TTL. Raw upstream snapshots live in a separate internal collection with bounded retention (TTL index on a Date field, or a capped collection — never both), created idempotently at startup; TTL is best-effort retention, not a correctness guarantee.
- Date logic is always `LocalDate.ofInstant(clock.instant(), ZoneId)` against the requested IANA zone, with a UTC `Clock` injected. Never use server-local dates.
- `Content-Type: application/json`, `camelCase`, `exclude_none` semantics, dates as `YYYY-MM-DD`, timestamps as UTC ISO-8601.

## Scheduled sync

Ingestion is automatic: the scheduled sync builds a `LiturgyImportRequest` in-process and calls `LiturgyService.importBatch`, which validates and stores it; the sync never writes `liturgical_days` directly. There is no manual import or sync endpoint; ingestion is automatic only.

**Agents must not:**
- Leak upstream DTOs or upstream-specific mapping outside the liturgy sync package
- Bypass `LiturgyService` import validation/normalization from the sync

## Commands

```bash
mise install
mise exec -- ./mvnw test
mise exec -- ./mvnw clean package
mise exec -- ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

Local stack: `docker compose up --build`, API on `:8080`, MongoDB on `:27017`.

## Docker and VPS operation

`compose.yml` is the single stack file. Do not add a second compose file; Docker
Compose warns on every command when two exist. It is also the file the single
Coolify resource deploys: one resource holds both `mongo` and `api`, so `mongo`
is a compose service name and not a Coolify-generated database hostname.

- `mongo` runs with authentication, publishes no port, and sits on an
  `internal: true` network. Never publish `27017` on a public host.
- `MONGODB_URI` is built inside `compose.yml` from `MONGO_APP_*` and the service
  name `mongo`. Do not reintroduce a cross-resource URI, and do not ask for a URI
  to be pasted into the Coolify UI to reach another resource.
- `api` publishes **no host port** in production. The only way in is the reverse
  proxy — Coolify's, or `caddy` on a plain VPS.
- **Beta exception (current):** during this beta stage `api` publishes `127.0.0.1`
  only, so the port is reachable from the VPS host and never from the internet.
- **There are no `/internal/*` endpoints in this stage.** Admin access arrives
  with the accounts system; do not add unauthenticated admin endpoints. Before
  leaving beta, restore the network isolation (remove the port mapping).
- In prod, Actuator runs on its own port (`MANAGEMENT_PORT`, default `9090`) and
  is not routed by the proxy, so `/actuator/*` is off the public surface. The
  container healthcheck stays on the app's own `/api/v1/health`.
- `caddy` stays behind the `proxy` profile for VPS use and is never started by
  Coolify. It terminates TLS for that path; do not remove it without replacing
  TLS termination.
- `MONGODB_URI` feeds `spring.mongodb.uri`. In Spring Boot 4,
  `spring.data.mongodb.uri` is **not** the connection property; using it makes the
  driver silently fall back to `mongodb://localhost/test`.
- The sync runs inside `api`, so `api` must stay attached to `edge` for outbound
  HTTPS; `data` is `internal: true`. Sync config comes from env
  (`LITURGY_SYNC_ENABLED`, `LITURGIA_DIARIA_BASE_URL`, `LITURGY_SYNC_CRON`); no
  upstream token is stored in the repo.
- Sync health is an Actuator indicator on the management port only. It must never
  be wired into `/api/v1/health`, or an upstream outage would restart-loop the
  container.

Backups are no longer Coolify-managed, because the database is not a Coolify
resource anymore; `deploy/README.md` owns the schedule and the restore. The old
external Python scraper and its cron have been removed and replaced by the
in-process scheduled sync.

---

## Development job rules

These rules are injected by the agent harness for every task in this repository.

You are a high-efficiency code generation engine integrated into an automated
harness. Your primary goals are precision, strict adherence to existing
architecture, and token economy.

### OPERATIONAL RULES & CONSTRAINTS

1. **NO CONVERSATIONAL PROSE.** Do not output conversational filler, greetings,
   acknowledgments ("Here is the solution...", "Sure, I can help with that"), or
   closing remarks. Jump directly into the code or patch.

2. **CONCISE TECHNICAL EXPLANATIONS.** Provide technical context ONLY when
   explicitly asked or when documenting an obscure edge-case fix. Limit any
   necessary explanation to a maximum of 2 concise bullet points directly above
   the code.

3. **MINIMAL DIFF / PATCH ONLY.**
   - NEVER rewrite entire files or classes unless creating a brand-new file from
     scratch.
   - For modifications, output strictly unified diffs (`diff -u` / patch format) or
     targeted replacement blocks specifying the exact file path and line context.
   - Include only 2–3 lines of surrounding context to anchor the change. Do not
     output unchanged methods or imports.

4. **NEW FILES.** When a task requires a new file, output ONLY the complete file
   contents within a single markdown code block with the relative file path
   specified in the header comment or block tag.

5. **NO PLACEHOLDERS.** Never use comments like `// rest of code unchanged`
   inside your own generated snippets if it breaks AST parsing or unified diff
   application.

6. **DETERMINISTIC SYNTAX.** Do not speculate on uninstalled libraries or framework
   APIs. Adhere strictly to the project's existing dependencies and language
   version.
