# Evangelizae API

O **Evangelizae** é um companheiro católico gratuito e de código aberto para ajudar na oração de cada dia. Seu propósito é ajudar as pessoas a encontrar tempo para rezar e participar da vida da Igreja, não prendê-las a uma tela. Este repositório contém a API: ela sincroniza a liturgia pela liturgia-diaria (v3), armazena um documento por dia no MongoDB e entrega os textos ao aplicativo sem inventar conteúdo nem apresentar o dia errado como o atual.

> **Teste fechado:** o aplicativo ainda está em teste fechado. Para participar, entre em contato com o [responsável pelo projeto](https://github.com/OtavioXimarelli) pelo GitHub.

O projeto segue três princípios:

- **Veritas** — sem textos devocionais ou datas do calendário litúrgico inventados.
- **Communio** — oração sem competição: sem recompensas, rankings ou rede social.
- **Missio** — um convite à comunidade e à vida paroquial, sem substituir a Igreja.

O [aplicativo móvel](https://github.com/OtavioXimarelli/evangelizae_app) e o [frontend web](https://github.com/OtavioXimarelli/Evangelizae) reúnem a liturgia diária e a oração do terço em uma experiência simples e respeitosa. Preferências e práticas pessoais permanecem no dispositivo nesta fase; esta API cuida somente dos dados litúrgicos de que os aplicativos precisam. A proposta é apoiar uma rotina de oração sem transformar a fé em métricas nem substituir a comunidade paroquial.

## Repositórios

| Repositório                                                            | O que é                                           |
| ---------------------------------------------------------------------- | ------------------------------------------------- |
| [evangelizae_app](https://github.com/OtavioXimarelli/evangelizae_app) | Aplicativo móvel (Flutter) — consumidor desta API |
| [Evangelizae](https://github.com/OtavioXimarelli/Evangelizae)          | Frontend web (PWA) — consumidor desta API         |

O aplicativo, o frontend web e esta API são mantidos em repositórios independentes. O contrato entre eles é o OpenAPI deste repositório (`openapi/evangelizae-v1.openapi.yml`), espelhado no frontend.

## O que a API entrega

A API serve a liturgia completa no fuso solicitado por dois endpoints públicos de leitura:

- **Dia atual** em `GET /api/v1/liturgy/today`.
- **Janela de sete dias** em `GET /api/v1/liturgy/week` (`hoje` no fuso solicitado + os seis dias seguintes), com os mesmos campos de `DailyLiturgy` para cada dia.
- **Data resolvida no servidor** a partir do fuso IANA informado (`timezone`) — nunca a data local do servidor.
- **Leituras agrupadas** (`FIRST_READING`, `SECOND_READING`, `PSALM`, `GOSPEL`, `EXTRA`) com título, referência, texto e **refrão do salmo**; formas longa e curta de uma leitura são itens irmãos do mesmo grupo.
- **Orações da missa** preenchidas (coleta, oferendas, comunhão) e **antífonas** de entrada e comunhão quando a fonte as fornece.
- **Cor litúrgica** e título da celebração principal do dia.
- **`503 LITURGY_UNAVAILABLE`** **honesto** quando o dia ainda não foi sincronizado — ontem nunca é servido como hoje. Na janela, qualquer um dos sete dias ausente ou inválido faz a resposta inteira falhar.
- **Fonte declarada** em toda resposta (`source.provider`, ex.: `LITURGIA_DIARIA`), sem alegação de endosso institucional.

Para manter os dados disponíveis, um sync automático busca a janela `[hoje, hoje+6]` em America/Sao_Paulo. Cada dia é validado antes da gravação; se uma data falhar, os dados já armazenados são preservados. Não há importação manual nem endpoint administrativo nesta fase.

## Tecnologia

- Java 25 · Spring Boot 4.1 (Spring MVC, feature-first)
- MongoDB (um documento por data litúrgica; payload bruto apenas em coleção interna com TTL)
- Maven · configuração em `src/main/resources/application.yml`
- Contrato canônico em `openapi/evangelizae-v1.openapi.yml` (versão `1.3.0-beta`)

## Endpoints públicos

```http
GET /api/v1/liturgy/today
X-Timezone: America/Sao_Paulo
Accept-Language: pt-BR
Accept: application/json
```

Os headers `X-Timezone` (fuso IANA) e `Accept-Language` (apenas `pt-BR`; primeira tag) são esperados do aplicativo. `?timezone=&locale=` permanece como fallback deprecado até a migração do frontend; os headers têm precedência. Não é preciso autenticação nem corpo. A resposta é `200` com `DailyLiturgy`, `400` para fuso/locale inválidos e `503` quando o dia não foi sincronizado ou o Mongo está indisponível.

A janela semanal usa os mesmos headers e fallback:

```http
GET /api/v1/liturgy/week
X-Timezone: America/Sao_Paulo
Accept-Language: pt-BR
Accept: application/json
```

A resposta é `{ "from": "YYYY-MM-DD", "to": "YYYY-MM-DD", "days": [DailyLiturgy × 7] }`, apenas lendo o Mongo; não há chamada externa durante a requisição.

O health check público fica em `GET /api/v1/health`; em produção o Actuator roda em porta própria (`MANAGEMENT_PORT`, padrão 9090) e não é roteado pelo proxy.

### Exemplo estrutural (texto litúrgico omitido intencionalmente)

```json
{
  "date": "2026-08-24",
  "title": "Titulo liturgico fornecido pela fonte",
  "color": "GREEN",
  "prayers": {
    "collect": "Texto da coleta",
    "offerings": "Texto das oferendas",
    "communion": "Texto da comunhao"
  },
  "groups": [
    {
      "kind": "PSALM",
      "items": [
        {
          "title": "Sl 23(24)",
          "reference": "Sl 23(24)",
          "text": "Texto do salmo",
          "refrain": "Refrao responsorial"
        }
      ]
    },
    {
      "kind": "GOSPEL",
      "items": [
        {
          "title": "Proclamacao do Evangelho",
          "reference": "Referencia fornecida pela fonte",
          "text": "Texto do evangelho"
        }
      ]
    }
  ],
  "source": {
    "provider": "LITURGIA_DIARIA",
    "fetchedAt": "2026-08-24T11:00:00Z",
    "freshness": "LIVE"
  },
  "antiphons": {
    "entrance": "Antifona de entrada",
    "communion": "Antifona de comunhao"
  }
}
```

Valores aceitos:

- `color`: `GREEN`, `WHITE`, `RED`, `PURPLE`, `ROSE`
- `kind`: `FIRST_READING`, `PSALM`, `SECOND_READING`, `GOSPEL`, `EXTRA`

`reflection` e `antiphons` são omitidos quando não há dados. Não há textos católicos embutidos como fallback: a fonte é a API liturgia-diaria v3, identificada em `source.provider` como `LITURGIA_DIARIA`; o rótulo `CNBB` é preservado nas linhas antigas. A decisão de redistribuição dos textos foi registrada em 2026-09-28 e não exige licença formal. Detalhes em `docs/DECISIONS_LITURGIA_DIARIA_SYNC.md` e `AGENTS.md`.

## Executar localmente

Requisitos: `mise`, ou JDK 25 e Maven 3.9.14, e Docker para o MongoDB.

```bash
cp .env.example .env   # ajuste os valores para o ambiente local
docker compose up -d mongo
docker compose run --rm mongo-setup   # cria o usuário do app no Mongo
mise install
mise exec -- ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

A API inicia em `http://localhost:8080/api/v1`. A configuração compartilhada **EvangelizaeApiApplication (local debug)** em `.run/` para o IntelliJ injeta o `MONGODB_URI` e habilita o sync (a cada 2 minutos no `.env` local, para o dia ser populado rápido em teste). Sem o Mongo no ar a aplicação sobe, mas `/today` responde `503`.

Com o sync habilitado (`LITURGY_SYNC_ENABLED=true`), aguarde o próximo tick do cron e confira:

```bash
curl -s http://localhost:8080/api/v1/liturgy/today -H "X-Timezone: America/Sao_Paulo" -H "Accept-Language: pt-BR"
curl -s http://localhost:8080/api/v1/liturgy/week -H "X-Timezone: America/Sao_Paulo" -H "Accept-Language: pt-BR"
```

Também é possível executar sem Maven local:

```bash
docker build -t evangelizae-api .
docker run --rm --env-file .env -p 8080:8080 evangelizae-api
```

## Próximo ciclo — contas e sincronização

O Cycle 1 foi aberto em 2026-11-26. O contrato canônico
(`openapi/evangelizae-v1.openapi.yml`, `1.3.0-beta`) descreve a fase 1A:
`POST /auth/register`, `/auth/login`, `/auth/refresh`, `/auth/logout` e
`GET`/`PATCH /users/me`. Esses endpoints ainda **não foram implementados**. O
espelho do contrato no repositório frontend precisa ser atualizado lá, não daqui.

Ficam fora desta fase, até nova decisão: recuperação de senha, verificação de e-mail,
histórico e sincronização de oração, migração Zustand, preferências no servidor
e planos espirituais. A criptografia do token, o armazenamento do refresh e o
provedor de e-mail ainda dependem de decisão.

## Configuração de produção

O Coolify usa **um único recurso** Docker Compose com os dois serviços
(`mongo` e `api`), a partir do `compose.yml`. Não há recurso de banco
separado: `mongo` é um nome de serviço do compose e `MONGODB_URI` é montado pelo
próprio arquivo, sem copiar uma URI do painel do Coolify.
Configure estas variáveis no ambiente do recurso:

```text
SPRING_PROFILES_ACTIVE=prod
PORT=8080
APP_CORS_ALLOWED_ORIGINS=https://evangelizae.com
LITURGY_SYNC_ENABLED=true
MONGO_DATABASE=evangelizae
MONGO_ROOT_USERNAME=evangelizae_root
MONGO_ROOT_PASSWORD=<openssl rand -hex 32>
MONGO_APP_USERNAME=evangelizae
MONGO_APP_PASSWORD=<openssl rand -hex 32>
```

`LITURGY_SYNC_ENABLED=true` é obrigatório em produção: sem ele nenhum dia novo é sincronizado (o padrão no compose é `false`). O cron pode ser ajustado com `LITURGY_SYNC_CRON` e a base da API com `LITURGIA_DIARIA_BASE_URL`.

`MONGODB_URI` é derivado dessas variáveis dentro do `compose.yml`; não deve ser
definido à mão. Em produção o Actuator roda em uma porta própria (`MANAGEMENT_PORT`,
padrão 9090), fora do proxy e da superfície pública.

Não copie `.env.example` diretamente para produção: substitua os placeholders
e mantenha `.env` fora do controle de versão.

Nesta fase não há endpoints administrativos (`/internal/*` não existe);
o acesso admin chegará com o sistema de contas.

O runbook completo — primeiro deploy, migracao do banco antigo, backup e
restore — esta em `deploy/README.md`.

## Verificacao

```bash
mise exec -- ./mvnw test
mise exec -- ./mvnw package
```

## Agradecimentos

Agradeço a [Dancrf](https://github.com/Dancrf) e aos colaboradores do projeto [liturgia-diaria](https://github.com/Dancrf/liturgia-diaria) por disponibilizarem a API pública que uso para sincronizar a liturgia.
