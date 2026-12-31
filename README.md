# Evangelizae API

**Evangelizae** é um companheiro católico gratuito e de código aberto para a oração diária. Este repositório é o backend: ele sincroniza automaticamente a liturgia do dia a partir da API liturgia-diaria (v3), armazena um documento normalizado por dia no MongoDB e serve o dia de hoje ao frontend — sem inventar conteúdo e sem apresentar um dia antigo como se fosse o atual.

> **Teste fechado:** o Evangelizae está atualmente em fase de teste fechado. Se você quiser testar o aplicativo, entre em contato com [@OtavioXimarelli](https://github.com/OtavioXimarelli) pelo GitHub.

Três princípios governam o produto:

- **Veritas** — nenhum texto devocional fabricado, nenhum calendário inventado.
- **Communio** — nenhum mecanismo de engajamento: sem streaks por recompensa, sem ranking, sem rede social.
- **Missio** — o app existe para enviar as pessoas de volta à vida paroquial, não para retê-las.

## Repositórios

| Repositório | O que é |
|---|---|
| [evangelizae_app](https://github.com/OtavioXimarelli/evangelizae_app) | Aplicativo móvel (Flutter) — consumidor desta API |
| [Evangelizae](https://github.com/OtavioXimarelli/Evangelizae) | Frontend web (PWA) — consumidor desta API |

Cada repositório é implantável de forma independente; o contrato que os liga é o OpenAPI deste repo (`openapi/evangelizae-v1.openapi.yml`), espelhado no frontend.

## O que a API entrega

Endpoints públicos de leitura com a liturgia completa no fuso solicitado:

- **Dia atual** em `GET /api/v1/liturgy/today`.
- **Janela de sete dias** em `GET /api/v1/liturgy/week` (`hoje` no fuso solicitado + os seis dias seguintes), com os mesmos campos de `DailyLiturgy` para cada dia.
- **Data resolvida no servidor** a partir do fuso IANA informado (`timezone`) — nunca a data local do servidor.
- **Leituras agrupadas** (`FIRST_READING`, `SECOND_READING`, `PSALM`, `GOSPEL`, `EXTRA`) com título, referência, texto e **refrão do salmo**; formas longa e curta de uma leitura são itens irmãos do mesmo grupo.
- **Orações da missa** preenchidas (coleta, oferendas, comunhão) e **antífonas** de entrada e comunhão quando a fonte as fornece.
- **Cor litúrgica** e título da celebração principal do dia.
- **`503 LITURGY_UNAVAILABLE` honesto** quando o dia ainda não foi sincronizado — ontem nunca é servido como hoje. Na janela, qualquer um dos sete dias ausente ou inválido faz a resposta inteira falhar.
- **Fonte declarada** em toda resposta (`source.provider`, ex.: `LITURGIA_DIARIA`), sem alegação de endosso institucional.

A ingestão é automática, não manual: um sync agendado dentro do próprio processo busca a janela de sete dias `[hoje, hoje+6]` (America/Sao_Paulo), valida cada dia antes de escrever, e falhas isoladas por data nunca apagam nem substituem um dia já armazenado. Não há endpoint manual de importação/sincronização nem token administrativo nesta fase — admin e autenticação chegam com o sistema de contas.

## Tecnologia

- Java 25 · Spring Boot 4.1 (Spring MVC, feature-first)
- MongoDB (um documento por data litúrgica; payload bruto apenas em coleção interna com TTL)
- Maven · configuração em `src/main/resources/application.yml`
- Contrato canônico em `openapi/evangelizae-v1.openapi.yml` (versão `1.3.0-beta`)

## Endpoint público

```http
GET /api/v1/liturgy/today
X-Timezone: America/Sao_Paulo
Accept-Language: pt-BR
Accept: application/json
```

`X-Timezone` (fuso IANA) e `Accept-Language` (apenas `pt-BR`; primeira tag) são obrigatórios via headers — pensados para o app mobile. Os antigos `?timezone=&locale=` seguem como fallback deprecado (headers têm precedência) até o frontend migrar. Sem autenticação e sem corpo. Respostas: `200` com o `DailyLiturgy`, `400` para fuso/locale inválidos, `503` quando o dia ainda não foi sincronizado (ou o Mongo está indisponível).

A janela semanal usa os mesmos headers e fallback:

```http
GET /api/v1/liturgy/week
X-Timezone: America/Sao_Paulo
Accept-Language: pt-BR
Accept: application/json
```

Ela retorna `{ "from": "YYYY-MM-DD", "to": "YYYY-MM-DD", "days": [DailyLiturgy × 7] }`, apenas lendo o Mongo; não faz chamada externa durante a requisição.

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

`reflection` e `antiphons` são opcionais e omitidos quando ausentes. Nenhum texto católico é embutido como fallback: a fonte é a API liturgia-diaria v3 (que agrega textos da CNBB e de outras fontes católicas confiáveis), nomeada em `source.provider` como `LITURGIA_DIARIA`; linhas antigas `CNBB` seguem sendo servidas com seu rótulo original. A redistribuição dos textos foi aprovada pelo responsável do projeto em 2026-09-28 e não exige licença formal. Decisões completas em `docs/DECISIONS_LITURGIA_DIARIA_SYNC.md` e `AGENTS.md`.

## Executar localmente

Requisitos: `mise`, ou JDK 25 e Maven 3.9.14, e Docker para o MongoDB.

```bash
cp .env.example .env   # ajuste os valores para o ambiente local
docker compose up -d mongo
docker compose run --rm mongo-setup   # cria o usuário do app no Mongo
mise install
mise exec -- ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

A API inicia em `http://localhost:8080/api/v1`. No IntelliJ, use a configuração compartilhada **EvangelizaeApiApplication (local debug)** em `.run/` — ela injeta o `MONGODB_URI` e habilita o sync (a cada 2 minutos no `.env` local, para o dia ser populado rápido em teste). Sem o Mongo no ar a aplicação sobe, mas `/today` responde `503`.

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

## Proximo ciclo — contas e sincronizacao

O responsavel pelo produto abriu o Cycle 1 em 2026-11-26. O contrato canonico
(`openapi/evangelizae-v1.openapi.yml`, `1.3.0-beta`) descreve a fase 1A:
`POST /auth/register`, `/auth/login`, `/auth/refresh`, `/auth/logout` e
`GET`/`PATCH /users/me`. Esses endpoints ainda **nao estao implementados**. O
espelho do contrato no repositorio frontend deve ser atualizado la, nao daqui.

Fora desta fase, ate nova decisao: recuperacao de senha, verificacao de e-mail,
historico e sincronizacao de oracao, migracao Zustand, preferencias no servidor
e planos espirituais. As decisoes de implementacao (criptografia do token,
armazenamento do refresh e provedor de e-mail) ainda dependem de confirmacao.

## Configuracao de producao

O Coolify deploya **um unico recurso** Docker Compose com os dois servicos
(`mongo` e `api`), a partir do `compose.yml`. Nao existe recurso de banco
separado: `mongo` e um nome de servico do compose e `MONGODB_URI` e montado pelo
proprio arquivo, entao nenhuma URI precisa ser copiada do painel do Coolify.
Configure no ambiente do recurso:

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

`MONGODB_URI` e derivado dessas variaveis dentro do `compose.yml`; nao a defina
a mao. Em prod o Actuator roda na porta propria (`MANAGEMENT_PORT`, padrao 9090)
e nao e roteado pelo proxy, entao `/actuator/*` fica fora da superficie publica.

Nao copie `.env.example` diretamente para producao: substitua os placeholders
e mantenha `.env` fora do controle de versao.

Nesta fase nao ha endpoints administrativos (`/internal/*` nao existe); acesso
admin chegara com o sistema de contas.

O runbook completo — primeiro deploy, migracao do banco antigo, backup e
restore — esta em `deploy/README.md`.

## Verificacao

```bash
mise exec -- ./mvnw test
mise exec -- ./mvnw package
```

## Agradecimentos

A ingestão da liturgia diária utiliza a API pública do projeto [liturgia-diaria](https://github.com/Dancrf/liturgia-diaria), criado e mantido por [Dancrf](https://github.com/Dancrf). Agradecemos ao autor e aos colaboradores por disponibilizarem esse serviço à comunidade.

Os textos e marcas de fontes originais, incluindo CNBB e Edições CNBB, pertencem aos seus respectivos titulares. O Evangelizae não afirma endosso institucional por essas fontes ou pelo projeto liturgia-diaria.
