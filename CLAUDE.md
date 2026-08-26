# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## O que é

**FinanceFlow** — backend REST de contas a pagar e receber (AP/AR). Java 21,
Spring Boot 3.5.6, PostgreSQL 16, Flyway, JWT. Código, pacotes e mensagens de
erro em **português**.

A execução é guiada por dois documentos, nesta ordem de autoridade:

- `docs/superpowers/plans/2026-08-22-ap-ar-v1.md` — o roteiro passo a passo
  (10 tasks = FASES 01–10). É o que se segue ao implementar.
- `docs/financeflow-arquitetura.md` — o mapa do sistema inteiro e o *porquê* de
  cada decisão (FASES 01–18, três anéis). É o que se consulta ao decidir.

Trabalho é feito **uma fase por vez, inline**. `main` é protegida: cada fase
sai numa branch `feature/<modulo>` e entra por Pull Request — não há push
direto. Não adiantar fases nem construir os anéis 2 e 3 sem pedido explícito.

Exceção já aplicada: a parte Docker da FASE 15 (Dockerfile multi-stage e
serviço `app` no compose) foi antecipada a pedido, para o projeto subir com um
comando. O CI dessa fase continua pendente.

## Comandos

```bash
docker compose up -d                     # Postgres local na porta 5434
docker compose --profile full up -d --build   # + backend containerizado
./mvnw clean test                        # suíte inteira
./mvnw test -Dtest=TituloTest            # uma classe
./mvnw test -Dtest=TituloTest#nasceAbertoComSaldoIgualAoValorOriginal
./mvnw spring-boot:run                   # precisa de APP_JWT_SECRET no ambiente
```

`*Test` = teste puro (JUnit, sem Spring, milissegundos).
`*IT` = teste de integração (Testcontainers, Postgres real).
O **surefire roda os dois** — a config de `<includes>` no `pom.xml` existe
justamente para isso; não há failsafe no build.

## Arquitetura

Monolito modular, **package-by-feature**. Cada feature (`parceiro`, `titulo`,
`relatorio`, `auth`) é uma pasta com suas camadas dentro; `shared` é o kernel
que todos usam e que não depende de ninguém.

Direção de dependência, dentro do módulo:

```
web (controller) → service → domain
                 → repository → domain
```

`domain` não tem seta saindo: `Titulo.java` compila e é testável sem Spring,
sem HTTP e sem banco. Se uma anotação de framework precisar entrar num método
de negócio, a regra foi quebrada.

Entre módulos: pode-se depender do **service e dos DTOs** de outro módulo,
nunca do repositório nem da entidade.

### A invariante central

`Titulo` é o agregado raiz e protege o próprio estado. **`saldo` e `status` não
existem como campo escrevível** — são derivados dos pagamentos. Não há
`setSaldo`, `setStatus` nem `addPagamento`; o único caminho é
`titulo.registrarPagamento(...)`, que valida antes de gravar. `Pagamento` tem
construtor package-private pelo mesmo motivo.

Corolário na API: não existe `PUT /titulos/{id}/saldo` nem
`PATCH /titulos/{id}/status`. Essa ausência é deliberada.

`VENCIDO` não é status persistido — depende da data da consulta
(`Titulo#vencidoEm`). Encargos (multa/juros) idem: função pura calculada sob
demanda, nunca gravada.

## Regras não-negociáveis

- **`double` e `float` proibidos** em produção. Dinheiro é `BigDecimal`,
  coluna `NUMERIC(19,2)`, percentual `NUMERIC(5,2)`.
- **Comparar `BigDecimal` com `compareTo`, nunca `equals`** (`10.0` ≠ `10.00`
  para `equals`). Toda divisão declara escala e `RoundingMode` — intermediário
  escala 10, monetário escala 2, `HALF_UP`.
- **Sem Lombok.** DTOs são `record`; entidades são classes com construtor de
  negócio que valida + um construtor `protected` vazio para o JPA.
- **Nenhuma interface com implementação única.** Services são classes concretas.
- **`ddl-auto: validate`.** O schema nasce das migrations Flyway. Migration
  aplicada é imutável — correção é um `V{n+1}__`, nunca editar a anterior.
- **`@Enumerated(EnumType.STRING)`**, nunca `ORDINAL`.
- **Todo `@ManyToOne` é `FetchType.LAZY`** (o default `EAGER` é armadilha de N+1).
- **Segredo só por variável de ambiente** (`APP_JWT_SECRET`). `.env` não vai
  para o git; `.env.example` é o template versionado. O compose lê `DB_NAME`,
  `DB_USER` e `DB_PASSWORD` do `.env`, com default `financeiro` para não
  invalidar o volume `financeiro-pgdata` já existente.

## Ambiente local (macOS + Colima)

Docker roda via **Colima**, não Docker Desktop. Três coisas herdadas de
depuração e que não devem ser "simplificadas" de volta:

1. Postgres do projeto publica em **5434** — 5432 e 5433 estão ocupadas por
   outros projetos da máquina.
2. `<testcontainers.version>1.21.4</testcontainers.version>` no pom: a versão
   que o Boot 3.5.6 fixa (1.21.3) negocia uma API velha demais para o Docker
   Engine 29.
3. `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE` no surefire: sem isso o Ryuk tenta
   montar o caminho do socket do host dentro da VM e falha.

`IntegracaoTest` usa **singleton container** (start em bloco `static`, sem
`@Testcontainers`/`@Container`) de propósito: aquela extensão para o container
ao fim de cada classe, enquanto o Spring cacheia o contexto entre classes — a
segunda classe a tocar o banco morreria com "connection refused".

Sintoma de porta que não encaminha (`docker ps` mostra a porta, `nc -z
localhost <porta>` falha): é o encaminhador do Colima. `colima restart`
resolve, **mas derruba os outros projetos** — confirmar com o Josué antes.
