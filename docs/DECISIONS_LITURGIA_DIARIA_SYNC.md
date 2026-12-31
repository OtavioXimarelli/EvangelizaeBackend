# Decisions — liturgia-diaria v3 in-process sync

Frozen 2026-12-19. These are the decisions the in-process sync implementation
must follow; changing one requires updating this file.

## Provider identity

- Stored and publicly exposed `source.provider` for synced days:
  **`LITURGIA_DIARIA`** (new `LiturgyImportRequest.SourceName` constant).
- Old rows keep their label. Old `CNBB` rows remain servable; rows with blank or
  legacy `mongodb` provider remain `503 LITURGY_UNAVAILABLE`.
- The CNBB-only import gate is relaxed to "exactly one PRIMARY source, any known
  `SourceName`". No secondary validation source is required; when none is run,
  `validation.status = VALID`, `sourcesCompared = 0`, warnings empty.

## Public model scope (beta allows additive changes)

Added or filled in this pass:

- `prayers.collect / offerings / communion` — filled from `oracoes.coleta /
  oferendas / comunhao`.
- `antiphons { entrance, communion }` — new optional object from
  `antifonas.entrada / comunhao`.
- `refrain` on psalm items — carried from `refrao` (field already existed,
  was never populated).
- Long/short reading forms — emitted as sibling items **under the parent's
  reading kind**, not flattened to `EXTRA`.
- `oracoes.extras[]` and `leituras[]` with `tipo: extra` — imported as `EXTRA`
  (no split into `SEQUENCE`/`ACCLAMATION` in this pass).

Explicitly out of scope:

- No multiple celebrations per day: one document per date, `principal: true` only;
  secondary celebrations are dropped.
- No public `celebrationId`.
- No public `liturgicalSeason` field; season stays internal and `week` stays
  `null` until the resolver boundaries are verified against known dates. `name`
  may be derived deterministically; if not shipped, all season fields are `null`.
- `antifonas` are exposed only through the new `antiphons` object above.

OpenAPI bump: current spec version is `1.1.0-cycle1`; the additive liturgy fields
ship under **`1.2.0-beta`** (edited in Phase 4, not before). The frontend mirror
and Flutter models are updated by their own repositories.

## Storage and retention

- Served collection `liturgical_days`: **no TTL**, history kept.
- Raw upstream payload: separate internal collection **`liturgy_sync_raw`** with
  `{ date, fetchedAt, url, sha256, body, expiresAt }`, **TTL index on `expiresAt`
  (Date) with `retentionDays = 90`**, created idempotently at startup. Never
  embedded in `liturgical_days`, never read by the public read path.
- Capped-collection retention is rejected for this pass (TTL chosen instead;
  never both).
- TTL is best-effort retention, not a correctness guarantee.

## Sync window and schedule

- Window: **`[today, today+6]`** (seven dates inclusive) where today is
  `LocalDate.ofInstant(clock.instant(), ZoneId.of("America/Sao_Paulo"))` using the
  injected UTC `Clock`. Explicit `dia`/`mes`/`ano` per date, never the upstream
  API's "today" and never `periodo`.
- Cron: `0 10 5,8,11,14 * * *`, `zone = "America/Sao_Paulo"`, gated by
  `app.liturgy.sync.enabled` (default `false`; false in tests).
- Failures are isolated per date; 404 is INFO-skip; no deletion or blanking of
  stored documents; no neighbour-day fallback.
- Sync health is an Actuator indicator only and must never feed
  `/api/v1/health`.
- Ingestion is automatic only: there is no manual import or sync endpoint
  and no admin token in this stage (admin arrives with accounts).
