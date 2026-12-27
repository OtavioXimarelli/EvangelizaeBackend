# Flutter: calling today's liturgy (header-based)

Contract: `openapi/evangelizae-v1.openapi.yml` → `GET /api/v1/liturgy/today`.
No query string, no auth, no body. The old `?timezone=&locale=` form is a
deprecated fallback (headers win) — do not use it in new mobile code.

## 1. Request

```http
GET /api/v1/liturgy/today HTTP/1.1
Host: <api-host>
X-Timezone: America/Sao_Paulo
Accept-Language: pt-BR
Accept: application/json
```

| Header | Value | Notes |
|---|---|---|
| `X-Timezone` | IANA zone of the device/user, e.g. `America/Sao_Paulo` | Required. The server resolves "today" in this zone (`LocalDate` in that zone), never the server's date. |
| `Accept-Language` | `pt-BR` | Required. Only `pt-BR` is supported; only the first tag is read (`pt-BR,pt;q=0.9` → `pt-BR`). |
| `Accept` | `application/json` | |

Equivalent curl, for manual testing:

```bash
curl -i https://<api-host>/api/v1/liturgy/today \
  -H "X-Timezone: America/Sao_Paulo" \
  -H "Accept-Language: pt-BR"
```

## 2. Dependencies

```bash
flutter pub add http flutter_timezone json_annotation
flutter pub add --dev build_runner json_serializable http_mock_adapter  # optional, for codegen/mocks
```

Hand-written `fromJson` below needs only `http` + `flutter_timezone`.
Base URL per environment, never hardcode per build:

```bash
flutter run --dart-define=API_BASE_URL=http://10.0.2.2:8080/api/v1   # Android emulator → host localhost
flutter run --dart-define=API_BASE_URL=http://localhost:8080/api/v1  # iOS simulator / desktop
flutter run --dart-define=API_BASE_URL=https://api.evangelizae.com/api/v1  # production
```

## 3. Service

```dart
// lib/liturgy/liturgy_service.dart
import 'dart:convert';
import 'dart:ui';
import 'package:flutter_timezone/flutter_timezone.dart';
import 'package:http/http.dart' as http;
import 'daily_liturgy.dart';

class ApiException implements Exception {
  ApiException(this.statusCode, this.code, this.message);
  final int statusCode;
  final String code;    // INVALID_REQUEST | LITURGY_UNAVAILABLE | STORAGE_UNAVAILABLE
  final String message;
  @override
  String toString() => 'ApiException($statusCode, $code, $message)';
}

class LiturgyService {
  LiturgyService({http.Client? client}) : _client = client ?? http.Client();

  static const _baseUrl = String.fromEnvironment(
    'API_BASE_URL',
    defaultValue: 'http://localhost:8080/api/v1',
  );
  final http.Client _client;

  Future<DailyLiturgy> fetchToday() async {
    final timezone = await FlutterTimezone.getLocalTimezone(); // IANA name
    final locale = PlatformDispatcher.instance.locale.toLanguageTag(); // e.g. pt_BR → pt-BR

    final response = await _client
        .get(
          Uri.parse('$_baseUrl/liturgy/today'),
          headers: {
            'X-Timezone': timezone,
            'Accept-Language': locale.replaceAll('_', '-'),
            'Accept': 'application/json',
          },
        )
        .timeout(const Duration(seconds: 15));

    if (response.statusCode == 200) {
      return DailyLiturgy.fromJson(
        jsonDecode(utf8.decode(response.bodyBytes)) as Map<String, dynamic>,
      );
    }
    // Error body: {timestamp, status, error, code, message, path}
    final error = jsonDecode(response.body) as Map<String, dynamic>? ?? {};
    throw ApiException(
      response.statusCode,
      error['code'] as String? ?? 'UNKNOWN',
      error['message'] as String? ?? response.body,
    );
  }
}
```

Notes:
- `PlatformDispatcher.instance.locale.toLanguageTag()` already yields `pt-BR`
  form on modern Flutter; the `replaceAll` is a harmless safeguard.
- The device may report `pt` or `en-US` — the API only accepts `pt-BR`
  (see §5). Until other locales ship, send the user's preferred supported
  locale explicitly rather than forwarding the raw OS locale blindly, e.g.
  `locale.startsWith('pt') ? 'pt-BR' : 'pt-BR'` — today the only valid
  value is `pt-BR`, so just send `pt-BR` if that is the app's current locale.
- Do not cache a stale day as "today": the date is resolved server-side
  from `X-Timezone`. Cache responses keyed by the returned `date`, and
  refetch when the local date rolls over.

## 4. Model (matches `DailyLiturgy` in the OpenAPI spec)

```dart
// lib/liturgy/daily_liturgy.dart
enum LiturgicalColor { GREEN, WHITE, RED, PURPLE, ROSE }
enum ReadingKind { FIRST_READING, PSALM, SECOND_READING, GOSPEL, EXTRA }
enum Freshness { LIVE, CACHED }

class DailyLiturgy {
  const DailyLiturgy({
    required this.date, required this.title, required this.color,
    required this.prayers, required this.groups, required this.source,
    this.reflection, this.antiphons,
  });

  final DateTime date;               // "YYYY-MM-DD"
  final String title;
  final LiturgicalColor color;
  final LiturgyPrayers prayers;      // fields nullable when absent upstream
  final List<LiturgyGroup> groups;   // min 1 item
  final LiturgySource source;
  final LiturgyReflection? reflection; // absent (null) when none
  final LiturgyAntiphons? antiphons;   // absent (null) when source has none

  factory DailyLiturgy.fromJson(Map<String, dynamic> json) => DailyLiturgy(
        date: DateTime.parse(json['date'] as String),
        title: json['title'] as String,
        color: LiturgicalColor.values.byName(json['color'] as String),
        prayers: LiturgyPrayers.fromJson(json['prayers'] as Map<String, dynamic>),
        groups: [
          for (final g in json['groups'] as List)
            LiturgyGroup.fromJson(g as Map<String, dynamic>),
        ],
        source: LiturgySource.fromJson(json['source'] as Map<String, dynamic>),
        reflection: json['reflection'] == null
            ? null
            : LiturgyReflection.fromJson(json['reflection'] as Map<String, dynamic>),
        antiphons: json['antiphons'] == null
            ? null
            : LiturgyAntiphons.fromJson(json['antiphons'] as Map<String, dynamic>),
      );
}

class LiturgyPrayers {
  const LiturgyPrayers({this.collect, this.offerings, this.communion});
  final String? collect;
  final String? offerings;
  final String? communion;
  factory LiturgyPrayers.fromJson(Map<String, dynamic> j) => LiturgyPrayers(
        collect: j['collect'] as String?,
        offerings: j['offerings'] as String?,
        communion: j['communion'] as String?,
      );
}

class LiturgyGroup {
  const LiturgyGroup({required this.kind, required this.items});
  final ReadingKind kind;
  final List<LiturgyReading> items;
  factory LiturgyGroup.fromJson(Map<String, dynamic> j) => LiturgyGroup(
        kind: ReadingKind.values.byName(j['kind'] as String),
        items: [
          for (final i in j['items'] as List)
            LiturgyReading.fromJson(i as Map<String, dynamic>),
        ],
      );
}

class LiturgyReading {
  const LiturgyReading({required this.title, required this.text, this.reference, this.refrain});
  final String title;
  final String? reference;
  final String text;
  final String? refrain; // psalm refrain, when present
  factory LiturgyReading.fromJson(Map<String, dynamic> j) => LiturgyReading(
        title: j['title'] as String,
        reference: j['reference'] as String?,
        text: j['text'] as String,
        refrain: j['refrain'] as String?,
      );
}

class LiturgySource {
  const LiturgySource({required this.provider, required this.fetchedAt, required this.freshness});
  final String provider;             // e.g. LITURGIA_DIARIA — show it in the UI
  final DateTime fetchedAt;          // UTC ISO-8601
  final Freshness freshness;
  factory LiturgySource.fromJson(Map<String, dynamic> j) => LiturgySource(
        provider: j['provider'] as String,
        fetchedAt: DateTime.parse(j['fetchedAt'] as String),
        freshness: Freshness.values.byName(j['freshness'] as String),
      );
}

class LiturgyReflection {
  const LiturgyReflection({required this.text, required this.attribution, this.reference});
  final String text;
  final String attribution;
  final String? reference;
  factory LiturgyReflection.fromJson(Map<String, dynamic> j) => LiturgyReflection(
        text: j['text'] as String,
        attribution: j['attribution'] as String,
        reference: j['reference'] as String?,
      );
}

class LiturgyAntiphons {
  const LiturgyAntiphons({this.entrance, this.communion});
  final String? entrance;
  final String? communion;
  factory LiturgyAntiphons.fromJson(Map<String, dynamic> j) => LiturgyAntiphons(
        entrance: j['entrance'] as String?,
        communion: j['communion'] as String?,
      );
}
```

## 5. Responses and error handling

| Status | `code` | Meaning | App behavior |
|---|---|---|---|
| `200` | — | `DailyLiturgy` | Render; optionally cache keyed by returned `date`. |
| `400` | `INVALID_REQUEST` | Missing/invalid `X-Timezone`, or locale ≠ `pt-BR` | Bug in the client, not user error: log `message`, check headers. Never retry as-is. |
| `503` | `LITURGY_UNAVAILABLE` | Today not synced yet / source not declared | Show "liturgy not yet available for today" — never substitute another day's document. |
| `503` | `STORAGE_UNAVAILABLE` | Backend storage unreachable | Show unavailable state; short backoff retry is acceptable. |
| network/timeout | — | Device offline etc. | Show offline state; may show a previously cached day **labeled with its real date**, never as today. |

Minimal usage:

```dart
FutureBuilder<DailyLiturgy>(
  future: LiturgyService().fetchToday(),
  builder: (context, snapshot) {
    if (snapshot.connectionState == ConnectionState.waiting) {
      return const Center(child: CircularProgressIndicator());
    }
    final error = snapshot.error;
    if (error is ApiException && error.code == 'LITURGY_UNAVAILABLE') {
      return const Text('A liturgia de hoje ainda não está disponível.');
    }
    if (error != null) return Text('Não foi possível carregar a liturgia.');
    final liturgy = snapshot.requireData;
    return Text('${liturgy.title} (${liturgy.color.name})');
  },
);
```

## 6. Checklist

- [ ] `API_BASE_URL` via `--dart-define`, no hardcoded host.
- [ ] `X-Timezone` from the device IANA zone (not a fixed offset like `-03:00`).
- [ ] `Accept-Language: pt-BR` — the only supported locale today.
- [ ] No query params on `/liturgy/today`; no auth header (public endpoint).
- [ ] `503 LITURGY_UNAVAILABLE` shows an unavailable state, never another day.
- [ ] `source.provider` displayed in the UI (provenance requirement).
- [ ] Nullable fields (`prayers.*`, `reflection`, `antiphons`, `refrain`) tolerated when absent.
