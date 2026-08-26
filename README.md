# FinanceFlow

Backend REST de contas a pagar e receber (AP/AR): títulos, baixa parcial,
encargos por atraso e relatório de aging.

Projeto de estudo construído em fases, uma por vez, com o domínio financeiro
como centro — a parte difícil de um sistema de contas não é o CRUD, é o
dinheiro: saldo, baixa parcial, concorrência e arredondamento.

> **Status:** Nível 1 em andamento — 3 de 10 fases. O domínio está implementado
> e testado; a camada REST ainda não existe. O [roadmap](#roadmap-de-aprendizado)
> mostra exatamente o que está pronto e o que não está.

---

## Stack

| Camada | Tecnologia |
|---|---|
| Linguagem | Java 21 |
| Framework | Spring Boot 3.5.6 — Web, Data JPA, Security, Validation |
| Banco | PostgreSQL 16 |
| Migrations | Flyway (`ddl-auto: validate`) |
| Autenticação | JWT (jjwt 0.13) — *planejado, FASE 06* |
| Documentação | springdoc-openapi / Swagger UI — *planejado, FASE 10* |
| Testes | JUnit 5, Testcontainers 1.21.4 |
| Build | Maven (wrapper incluso) |
| Infra | Docker + Docker Compose (multi-stage) |
| Frontend | Angular — *planejado, Nível 3* |

Código, pacotes e mensagens de erro em **português**, por decisão de domínio:
o vocabulário do negócio (título, parceiro, baixa, aging) não tem tradução
limpa e traduzir pela metade gera `TituloRepository.findByStatusVencido`.

---

## Como rodar localmente

**Pré-requisitos:** JDK 21 e Docker.

```bash
git clone https://github.com/josuelindermanndasilva1-tech/FinanceFlow.git
cd FinanceFlow

cp .env.example .env      # ajuste APP_JWT_SECRET (mínimo 32 caracteres)
```

### Desenvolvimento — banco em container, app na máquina

```bash
docker compose up -d      # sobe só o PostgreSQL, na porta 5434
./mvnw spring-boot:run
```

Mantém hot reload e debugger. É o ciclo do dia a dia.

### Máquina limpa — sistema inteiro em container

```bash
docker compose --profile full up -d --build
```

Sobe PostgreSQL + backend. O backend **só inicia depois que o healthcheck do
banco passa** — sem isso o Flyway falharia tentando migrar um Postgres que
ainda está inicializando.

| Serviço | Porta no host | Ajustável por |
|---|---|---|
| PostgreSQL | `5434` | — |
| Backend | `8081` | `APP_PORT` no `.env` |

Portas fora do default porque `5432`, `5433` e `8080` costumam estar ocupadas
por outros projetos na mesma máquina. Dentro da rede do Compose os serviços
continuam em `5432` e `8080`.

O `Dockerfile` é multi-stage: o estágio de build (JDK + Maven + `~/.m2`) pesa
~800 MB e é descartado; a imagem final carrega só o JRE e o jar, e roda como
usuário não-root.

### Testes

```bash
./mvnw clean test              # suíte inteira
./mvnw test -Dtest=TituloTest  # só o domínio, sem Spring e sem banco
```

`*Test` são testes puros (milissegundos). `*IT` sobem um PostgreSQL real via
Testcontainers e precisam de Docker rodando.

---

## Arquitetura

Monolito modular, **package-by-feature**. Cada feature é uma pasta com suas
camadas dentro; `shared` é o kernel que todos usam e que não depende de ninguém.

```
src/main/java/financialexplore/com/demo/
├── parceiro/      Parceiro, TipoParceiro, ParceiroRepository
├── titulo/        Titulo, Pagamento, StatusTitulo, TipoTitulo, TituloRepository
├── shared/        RegraDeNegocioException
└── DemoApplication.java
```

Direção de dependência dentro do módulo:

```
web (controller) → service → domain
                 → repository → domain
```

`domain` não tem seta saindo. `Titulo.java` compila e é testável sem Spring,
sem HTTP e sem banco — se uma anotação de framework precisar entrar num método
de negócio, a regra foi quebrada.

Entre módulos: pode-se depender do **service e dos DTOs** de outro módulo,
nunca do repositório nem da entidade.

---

## Decisões de design

- **Um `Titulo` para pagar e receber.** Mesmo ciclo de vida, mesma regra de
  encargos; o que muda é a contraparte. Duas entidades seriam duas cópias da
  mesma lógica, que divergem no primeiro bug corrigido só de um lado.

- **Saldo e status são derivados dos pagamentos, nunca escritos pela API.**
  Não existe `setSaldo`, `setStatus` nem `addPagamento` — o único caminho é
  `titulo.registrarPagamento(...)`, que valida antes de gravar. Corolário: não
  existe `PUT /titulos/{id}/saldo` nem `PATCH /titulos/{id}/status`. **Essa
  ausência é deliberada** — um endpoint que escreve saldo direto é um endpoint
  que permite saldo negativo.

- **`VENCIDO` não é status armazenado.** Depende da data da consulta, então é
  calculado (`Titulo#vencidoEm`). Um campo calculado nunca fica desatualizado;
  um campo persistido exige um job noturno que alguém vai esquecer de rodar.

- **Encargos não são persistidos.** Multa e juros são função pura do saldo e da
  data de referência.

- **`BigDecimal` em todo valor monetário; `double` e `float` proibidos em
  produção.** `double` não representa `0.10` exatamente — em dinheiro isso vira
  divergência de centavos que ninguém consegue explicar seis meses depois.
  Comparação sempre por `compareTo`, nunca `equals` (`10.0` ≠ `10.00` para
  `equals`). Toda divisão declara escala e `RoundingMode`.

- **Sem Lombok.** DTOs são `record`; entidades são classes com construtor de
  negócio que valida, mais um construtor `protected` vazio para o JPA. O
  construtor que valida é a razão de não haver Lombok: `@Data` gera setters
  que furam toda invariante acima.

- **Nenhuma interface com implementação única.** Services são classes concretas.

- **Schema nasce das migrations Flyway, com `ddl-auto: validate`.** Migration
  aplicada é imutável — correção é um `V{n+1}__`, nunca editar a anterior.

Design completo em [`docs/financeflow-arquitetura.md`](docs/financeflow-arquitetura.md).

---

## Roadmap de aprendizado

O projeto é planejado em **três anéis**, cada um entregável e demonstrável
sozinho. O risco número um seria começar pelo anel 3 (dashboard e Angular são
os mais visíveis) e nunca terminar o anel 1.

### Base — concluído

- [x] Build Java 21 + Spring Boot 3.5, Maven wrapper
- [x] PostgreSQL 16 via Docker Compose com healthcheck
- [x] Flyway + `ddl-auto: validate`
- [x] Testcontainers com singleton container
- [x] Segredos por variável de ambiente
- [x] Dockerfile multi-stage + orquestração via Compose

### Nível 1 — Núcleo AP/AR · em andamento (3/10)

- [x] **FASE 01** — Fundação do build e da infraestrutura
- [x] **FASE 02** — `Parceiro`: primeira entidade e o ciclo Flyway/JPA
- [x] **FASE 03** — `Titulo` e `Pagamento`: as invariantes de saldo e status
- [ ] **FASE 04** — Cálculo de encargos por atraso (multa + juros pro rata)
- [ ] **FASE 05** — Tratamento de erros padronizado (RFC 7807)
- [ ] **FASE 06** — Autenticação JWT e autorização por papel
- [ ] **FASE 07** — CRUD de parceiros
- [ ] **FASE 08** — Títulos e baixa de pagamento (lock otimista)
- [ ] **FASE 09** — Relatório de aging
- [ ] **FASE 10** — Swagger, documentação e fechamento do v1

### Nível 2 — Caixa · planejado

- [ ] **FASE 11** — Categorias
- [ ] **FASE 12** — Contas financeiras, movimentos e transferências

### Nível 3 — Comercial, visão e frontend · planejado

- [ ] **FASE 13** — Faturas
- [ ] **FASE 14** — Dashboard, relatórios e auditoria
- [ ] **FASE 15** — CI no GitHub Actions *(a parte Docker foi antecipada)*
- [ ] **FASE 16** — Angular: fundação e autenticação
- [ ] **FASE 17** — Angular: telas de negócio
- [ ] **FASE 18** — Polimento final

---

## Fora do escopo

Estorno de pagamento · multiempresa · contabilidade de partida dobrada ·
conciliação bancária · refresh token · títulos recorrentes · anexo de documentos.

---

## Convenções do repositório

### Commits — [Conventional Commits](https://www.conventionalcommits.org/)

```
<tipo>(<escopo opcional>): <descrição no imperativo, minúscula, sem ponto final>
```

| Tipo | Uso |
|---|---|
| `feat` | nova funcionalidade de negócio |
| `fix` | correção de bug |
| `docs` | apenas documentação |
| `refactor` | muda estrutura sem mudar comportamento |
| `test` | adiciona ou corrige testes |
| `build` | build, dependências, Maven |
| `chore` | infraestrutura, configuração, tarefas de repositório |

```bash
feat(titulo): calcular multa e juros pro rata sobre o saldo
fix(parceiro): rejeitar documento duplicado com 409 em vez de 500
```

### Branches

`main` é protegida: sem push direto, sem force-push, merge apenas por Pull
Request.

| Padrão | Uso |
|---|---|
| `feature/<modulo>` | funcionalidade nova — `feature/auth`, `feature/dashboard` |
| `fix/<descricao>` | correção |
| `chore/<descricao>` | infraestrutura e repositório |
| `docs/<descricao>` | documentação |

Branches são criadas **quando a fase começa**, não antes.

```bash
git checkout -b feature/encargos
# ... commits ...
git push -u origin feature/encargos
gh pr create --fill
```
