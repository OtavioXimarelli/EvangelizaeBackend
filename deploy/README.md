# Deploy runbook

Production is **one** Coolify resource: a Docker Compose application built from
this repository's `compose.yml`, holding both `mongo` and `api`. There is no
separate database resource to point at — `mongo` is a service name inside the
compose project, and `compose.yml` builds `MONGODB_URI` from it. A plain VPS run
of the same file also works, with `caddy` behind the `proxy` profile.

## Where things live

| Deployment | Compose project dir | TLS |
|---|---|---|
| Coolify | `/data/coolify/services/<resource uuid>` | Coolify proxy (`api.evangelizae.com` → `api:8080`) |
| Plain VPS | wherever the repo is checked out | `docker compose --profile proxy up -d` |

There are no `/internal/*` admin endpoints in this stage (accounts are
planned); remove the `127.0.0.1` port binding before leaving beta.

## First deploy (Coolify)

Create the resource: New → Application → Docker Compose.

- **Repository / branch:** this repo, `main`
- **Docker compose file location:** `/compose.yml`
- **Service:** `api` — **Port:** `8080`
- **Domains:** `api.evangelizae.com` (Coolify proxy + automatic TLS)

**Do not create a Dockerfile/Docker Image resource.** `Dockerfile` only builds the
API image; `compose.yml` starts both `api` and `mongo` and constructs the API's
`MONGODB_URI`. If logs say `Dockerfile or Docker Image based deployment detected`,
Coolify is using the wrong resource type. Changing environment variables cannot
make that resource start the Compose `mongo` service. Configure it as a Docker
Compose resource with the file path above.

- **Environment variables** (same names as `.env.example`, set in the Coolify UI,
  never committed):

```env
APP_CORS_ALLOWED_ORIGINS=https://evangelizae.com
MONGO_DATABASE=evangelizae
MONGO_ROOT_USERNAME=evangelizae_root
MONGO_ROOT_PASSWORD=<openssl rand -hex 32>
MONGO_APP_USERNAME=evangelizae
MONGO_APP_PASSWORD=<openssl rand -hex 32>
```

DNS for the domain must already resolve to the VPS, or the certificate fails to
issue. Deploy, then confirm from the host before exposing anything:

```bash
cd /data/coolify/services/<resource-uuid>
docker compose ps          # mongo healthy, api up
docker compose logs api | grep -i 'started\|mongo'
curl -fsS https://api.evangelizae.com/api/v1/health   # from your machine
```

`mongo-setup` runs inline after Mongo is healthy and creates or updates the API's
least-privileged user, including on existing volumes. Confirm `mongo-setup`
exits successfully before expecting the API to start.

## Migrating from the old standalone Mongo resource

The production database starts empty, so no snapshot or restore is needed: deploy
the compose resource (empty database, `/today` answers 503) and run the import
pipeline against it. Keep the old standalone Mongo resource around for a week as a
safety net before deleting it; there is nothing to reconcile into the new store.

```bash
# 1. Create and deploy the compose resource (empty database, /today answers 503).

# 2. Verify /today and one import round-trip.

# 3. Stop the old Mongo resource. Keep it for a week before deleting it.
```

## Verifying the topology

What the topology guarantees today, and what it does not:

```bash
# Public surface answers.
curl -fsS https://api.evangelizae.com/api/v1/health

# There is no admin surface in this stage.
curl -s -o /dev/null -w '%{http_code}\n' -X POST \
  https://api.evangelizae.com/internal/v1/liturgy/sync
# expect 404 — /internal/* does not exist until accounts land

# Actuator is not on the public port at all.
curl -s -o /dev/null -w '%{http_code}\n' https://api.evangelizae.com/actuator/health
# expect 404 — management runs on 9090 inside the container and is unrouted

# Mongo is not listening on the host at all.
ss -lntp | grep 27017 || echo '27017 not listening — correct'
```

## Provider gate

The API refuses to serve a document whose `provider` is blank or a legacy
storage label such as `mongodb` — it answers `503` rather than guessing the
source. Any named provider is servable (`CNBB` legacy rows and `LITURGIA_DIARIA`
synced rows alike). The former CNBB-only reconciliation gate was removed with
that rule: the in-process sync upserts by ISO date with the correct provider
on its next run. For an active `503`, first
run `docker compose ps` and inspect `docker compose logs --since=30m api mongo`;
a storage outage must be repaired before attempting an import.

## Liturgy data (automatic sync)

Ingestion is automatic: the in-process scheduled sync (liturgia-diaria v3)
fetches the seven-date `[today, today+6]` window on a cron; enable it with
`LITURGY_SYNC_ENABLED=true` (see `.env.example`). There is no manual import or
sync endpoint in this stage.

Re-syncing a date is safe: documents are keyed by ISO date, so a repeat sync
replaces rather than duplicates.

## Backups

`mongo_data` is the only stateful volume. It is a named volume in the compose
project, so Coolify's database backups do not apply — the schedule is yours:

```bash
# /etc/cron.daily/evangelizae-backup  (chmod +x)
#!/bin/bash
set -euo pipefail
mkdir -p /var/backups
cd /data/coolify/services/<resource-uuid>
docker compose exec -T mongo sh -c '
  mongodump --archive \
    --username="$MONGO_INITDB_ROOT_USERNAME" \
    --password="$MONGO_INITDB_ROOT_PASSWORD" \
    --authenticationDatabase=admin
' | gzip > "/var/backups/evangelizae-$(date +%F).gz"
```

Keep the copy off the VPS too — a dump on the same disk as the database is not a
backup:

```bash
rclone copy "/var/backups/" b2:evangelizae-backups/
```

Restore is the reverse of the migration step. Connect as root, since the app user
is `readWrite` only and `--drop` needs more. `--drop` is destructive: verify the
archive and rehearse the restore on a scratch deployment before relying on it.

```bash
set -euo pipefail
cd /data/coolify/services/<resource-uuid>
gunzip -c "/var/backups/evangelizae-$(date +%F).gz" | \
  docker compose exec -T mongo sh -c '
    mongorestore --archive --drop \
      --username="$MONGO_INITDB_ROOT_USERNAME" \
      --password="$MONGO_INITDB_ROOT_PASSWORD" \
      --authenticationDatabase=admin
  '
```

The liturgical collection is ~365 documents per year, plus at most one reflection
per date, so a nightly dump is small. There is no migration framework and no
schema history to reconcile. Legacy documents with non-date `_id`s are
unreachable by the API's date lookup, so confirm your production collection is
date-keyed before trusting a restore.

## Updating

A push to `main` redeploys the compose resource: Coolify rebuilds the `api`
image and recreates that container. `mongo` is only restarted if its own
configuration changed, and its data lives in `mongo_data` either way.

On a plain VPS, the same thing by hand:

```bash
git pull && docker compose build && docker compose up -d
```

`server.shutdown: graceful` plus a 10s cap in `application.yml` means `up -d`
replaces the api without dropping in-flight reads. Watch for the container to
reach `healthy` before assuming the deploy landed.
