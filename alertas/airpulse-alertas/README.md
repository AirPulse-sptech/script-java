# AirPulse — Serviço Java de Alertas (Jira)

Serviço que lê os arquivos Gold de alertas no S3 e cria/issues no Jira.

## Modos de execução

### Produção (scheduler de 1 min)

```
ENTRYPOINT da imagem: java -jar /app/app.jar  (classe school.sptech.Main)
```

Regra:
1. Lista `*_gold_alertas.json` no bucket/prefixo
2. Consolida eventos por `alerta_id` (fica com o mais recente)
3. **Cria issue apenas para `em_aberto_apos_evento == true`** (alertas abertos)
4. Idempotência: pula se já existir issue com a label canônica `alerta-<id>`

### Backfill (execução única)

```
docker compose run --rm --entrypoint "" alertas-java \
  java -cp /app/app.jar \
  school.sptech.airpulse.alertas.backfill.BackfillMain
```

Regra:
1. Lista e lê **todos** os arquivos Gold
2. Agrupa por `alerta_id` e pega o **primeiro evento** (abertura, menor `ts_evento`)
3. **Cria issue para todos** (abertos **e** encerrados — o fechamento é manual no Jira)
4. Idempotência pela mesma label canônica; adiciona label `backfill` e sufixo `[BACKFILL]` no summary

### Relatório semanal em PDF

Com o JAR empacotado, execute a partir deste módulo:

```bash
java -cp target/airpulse-alertas-1.0-SNAPSHOT-jar-with-dependencies.jar \
  school.sptech.geracaoPDF.RelatorioMain 2026-11-23
```

Informe a segunda-feira da semana desejada. Ao omitir a data, o comando usa a última semana completa no horário de São Paulo. O arquivo fica em `output/pdf/`. Você pode informar outro caminho como segundo argumento.

#### Envio por e-mail via Resend

A opção `--email` vai antes da data e envia o PDF como anexo depois de salvar o arquivo. Crie uma chave com permissão de envio na Resend e configure `RESEND_API_KEY` e `RELATORIO_EMAIL_PARA`. [Chaves da API da Resend](https://resend.com/docs/dashboard/api-keys/introduction)

O remetente padrão, `onboarding@resend.dev`, permite testar com o e-mail da sua própria conta Resend. Para enviar a outros destinatários, verifique um domínio na Resend e configure `RELATORIO_EMAIL_DE` com um endereço desse domínio. [Regras de envio com resend.dev](https://resend.com/docs/knowledge-base/403-error-resend-dev-domain)

Na EC2, com a imagem atualizada:

```bash
cd /home/ubuntu/airpulse
mkdir -p relatorios
read -rsp 'Chave da Resend: ' RESEND_API_KEY
printf '\n'
export RESEND_API_KEY
export RELATORIO_EMAIL_PARA='email-da-sua-conta@example.com'

docker compose --env-file deploy-java.env run --rm --no-deps \
  --user "$(id -u):$(id -g)" \
  --volume "$PWD/relatorios:/app/output/pdf" \
  -e RESEND_API_KEY -e RELATORIO_EMAIL_DE -e RELATORIO_EMAIL_PARA \
  --entrypoint java alertas-java \
  -cp /app/app.jar school.sptech.geracaoPDF.RelatorioMain --email 2026-11-23
```

O PDF fica em `relatorios/` mesmo se o envio falhar. Cada execução com `--email` solicita um envio. A geração e o envio são feitos sob demanda.

## Build (Maven roda dentro do Docker — multi-stage)

```bash
./build-and-push.sh
```

Faz:
1. `docker build` (multi-stage: Maven compila + gera fat JAR → JRE runtime)
2. **Sanity check**: roda o `BackfillMain` dentro da imagem e confirma que a classe existe no JAR
3. Push das tags `v<data>-<gitshort>` e `latest` para o Docker Hub

## Variáveis de ambiente

| Variável | Produção | Backfill | Default |
|----------|:--------:|:--------:|---------|
| `JIRA_BASE_URL` | ✅ | ✅ | — |
| `JIRA_EMAIL` | ✅ | ✅ | — |
| `JIRA_API_TOKEN` | ✅ | ✅ | — |
| `JIRA_ALERT_PROJECT_KEY` | ✅ | ✅ | — |
| `JIRA_ALERT_ISSUE_TYPE` | ✅ | ✅ | `Task` |
| `aws_s3_bucket` | ✅ | ✅ | — |
| `aws_s3_alertas_prefix` | ✅ | ✅ | `03-gold/` |
| `aws_region` | ✅ | ✅ | `us-east-1` |

Credenciais AWS: `DefaultCredentialsProvider` (env vars `AWS_ACCESS_KEY_ID`/`AWS_SECRET_ACCESS_KEY`/`AWS_SESSION_TOKEN` ou role da EC2).

## Deploy na EC2

```
web-site-airpulse/deployjava.sh <IP_EC2> [--run-backfill]
```
- Pull-based (não builda na EC2)
- Usa `deploy-java.env` (não sobrescreve o `deploy.env` do Node)

Rollback: fixe `JAVA_IMAGE_TAG=<tag anterior>` antes de rodar o deploy.

## Label canônica (compartilhada com o backend Node)

```
alerta-<alerta_id com [^A-Za-z0-9._-] trocado por "-">
```
Ex.: `fmc-01:PLACA_A:cpu_pct:2026-11-26T10:00:00.123Z` → `alerta-fmc-01-PLACA_A-cpu_pct-2026-11-26T10-00-00.123Z`

Há teste nos dois lados (Java: `AlertaIntegracaoTest`; Node: `jiraIntegracao.test.js`) garantindo a mesma regra.

## Estrutura

```
src/main/java/school/sptech/
  Main.java                 # scheduler produção (1 min)
  config/Jira.java          # client REST Jira (criar/buscar por label)
  config/S3Provider.java    # client S3 (DefaultCredentialsProvider)
  service/                  # lister, reader, consolidador
  util/                     # LogUtils + AlertUtils (regras canônicas compartilhadas)
src/main/java/school/sptech/airpulse/alertas/backfill/
  BackfillMain.java         # entry point do backfill
  BackfillRunner.java       # lógica do backfill (todos os alerta_id)
src/test/java/              # testes de integração (S3 mockado + HttpServer Jira falso)
```
