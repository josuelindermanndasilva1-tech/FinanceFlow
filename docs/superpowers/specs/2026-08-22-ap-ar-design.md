# Sistema de Contas a Pagar e Receber — Design

**Data:** 2026-08-22
**Status:** aprovado para planejamento

## 1. Objetivo

Backend REST para gestão de contas a pagar e a receber de uma empresa. O sistema
registra títulos financeiros, recebe pagamentos parciais, calcula encargos por
atraso e produz o relatório de aging (vencidos por faixa).

O critério que separa este sistema de um CRUD: **nenhum valor derivado é
editável pela API**. Saldo e status são consequência dos pagamentos registrados,
nunca campos que alguém escreve.

### Fora do escopo do v1

Documentados como extensão futura, deliberadamente não construídos:

- Estorno e cancelamento de pagamento
- Multiempresa (multi-tenant)
- Contabilidade de partida dobrada, plano de contas, balancete
- Conciliação bancária e importação de extrato
- Refresh token
- Títulos recorrentes e parcelamento automático
- Anexo de documentos (nota fiscal, boleto)

## 2. Stack

| Item | Escolha | Por quê |
|---|---|---|
| Java | 21 (LTS) | Já instalado na máquina; `record` nativo dispensa Lombok |
| Spring Boot | 3.5.x | Linha estável com o ecossistema todo compatível. O passo 1 do plano fixa a versão exata que resolve e o build prova |
| Persistência | Spring Data JPA + PostgreSQL 16 | — |
| Migrations | Flyway, `ddl-auto=validate` | O schema é versionado em SQL; o Hibernate só confere. Nunca `update` |
| Segurança | Spring Security 6 + JJWT 0.13.0 | Versão confirmada na documentação oficial |
| Validação | Bean Validation (`spring-boot-starter-validation`) | `@Valid` nos DTOs de entrada; erro traduzido em 400 |
| Docs | springdoc-openapi-starter-webmvc-ui 2.8.x | Swagger UI em `/swagger-ui.html` |
| Testes | JUnit 5, Mockito, Testcontainers | Sem H2 — ver seção 9 |
| Build | Maven (wrapper `./mvnw`) | `mvn` não está no PATH da máquina |

**Sem Lombok.** DTOs são `record` (recurso nativo do Java 21). Entidades são
classes normais com métodos de negócio. Getter/setter gerado por anotação
esconderia exatamente a parte que importa aqui: o encapsulamento.

## 3. Modelo de domínio

```
Usuario (login, senhaHash, papel)

Parceiro (nome, documento, tipo: CLIENTE | FORNECEDOR)
   |
   +--< Titulo (tipo, numeroDocumento, valorOriginal, emissao, vencimento,
   |            status, multaPercentual, jurosMensalPercentual, @Version)
   |
          +--< Pagamento (valor, dataPagamento, observacao)
```

### 3.1 A decisão central: um `Titulo`, não dois

Contas a pagar e a receber compartilham o ciclo de vida inteiro — nascem com
valor e vencimento, recebem baixas parciais, acumulam encargos, envelhecem no
aging. O que muda é a contraparte e o sinal no fluxo de caixa.

Duas entidades significariam duas cópias do cálculo de juros, duas do saldo,
duas do aging — e uma delas ficaria para trás no primeiro bug fix. Um enum
`TipoTitulo { PAGAR, RECEBER }` resolve com uma regra só.

### 3.2 Invariantes (isto é POO, não Spring)

`Titulo` protege seu próprio estado. Não existe `setSaldo`, não existe
`setStatus`. A classe expõe comportamento:

```java
public void registrarPagamento(BigDecimal valor, LocalDate data)
public BigDecimal saldo()
public EncargosCalculados encargos(LocalDate dataReferencia)
```

Invariantes que a entidade garante, sempre:

1. `saldo() == valorOriginal - soma(pagamentos)` — sempre, por construção
2. Nunca aceita pagamento que deixe o saldo negativo
3. Nunca aceita pagamento de valor <= 0
4. `status` é derivado do saldo, nunca atribuído de fora
5. Título com saldo zero não aceita mais pagamento

Por que isso importa: se um único caminho no código pudesse escrever saldo
diretamente, todas as garantias acima viram "esperamos que ninguém faça isso".
Encapsulamento aqui não é estilo, é o que torna o bug impossível em vez de
improvável.

### 3.3 Tipos monetários

- Java: `BigDecimal`. **`double` é proibido no projeto inteiro.**
- Postgres: `NUMERIC(19,2)`
- Toda divisão (juros pro rata) declara escala e `RoundingMode` explicitamente.
  Divisão de `BigDecimal` sem escala lança `ArithmeticException` em dízima —
  isso é a linguagem te obrigando a decidir, não um obstáculo.
- Cálculo intermediário com escala 10; resultado final arredondado para 2 casas
  com `RoundingMode.HALF_UP`.

### 3.4 Concorrência

`Titulo` tem `@Version` (lock otimista). Dois pagamentos simultâneos de R$ 6.000
num título de R$ 10.000 precisam resultar em um sucesso e um erro — não em saldo
negativo. A segunda transação falha com `OptimisticLockingFailureException`,
traduzida para **409 Conflict**.

Isso não é over-engineering: é o caminho do dinheiro, e a alternativa é
corrupção silenciosa de saldo.

## 4. Máquina de estados

```
             registrarPagamento (parcial)
   ABERTO ─────────────────────────────> PARCIALMENTE_PAGO
      │                                       │
      │ registrarPagamento (total)            │ registrarPagamento (total)
      └──────────────> QUITADO <──────────────┘
```

| Status | Definição |
|---|---|
| `ABERTO` | Nenhum pagamento registrado |
| `PARCIALMENTE_PAGO` | `0 < soma(pagamentos) < valorOriginal` |
| `QUITADO` | `soma(pagamentos) == valorOriginal`; não aceita mais pagamento |

**`VENCIDO` não é status armazenado.** Estar vencido é `vencimento < hoje && saldo > 0`
— uma função da data de consulta, calculada na hora. Persistir isso exigiria um
job noturno virando registros, que erra em fuso horário, falha em silêncio e
deixa o banco mentindo até a próxima execução. Um campo calculado não tem como
ficar desatualizado.

## 5. Regras de negócio

### 5.1 Baixa parcial

- `valor <= 0` → **400 Bad Request** (validação de entrada)
- `valor > saldo()` → **422 Unprocessable Entity** (regra de negócio)
- Título `QUITADO` → **422**
- `dataPagamento` no futuro → **400**
- Sucesso: cria `Pagamento`, recalcula `status`, retorna o título atualizado

### 5.2 Encargos por atraso

Calculados na consulta, **não persistidos**. Entrada: `dataReferencia` (default: hoje).

```
diasAtraso = dias entre vencimento e dataReferencia
se diasAtraso <= 0 ou saldo == 0:
    multa = 0, juros = 0
senão:
    multa = saldo * (multaPercentual / 100)
    juros = saldo * (jurosMensalPercentual / 100) / 30 * diasAtraso
totalDevido = saldo + multa + juros
```

- Multa: percentual fixo aplicado **uma vez** sobre o saldo
- Juros: pro rata die, mês comercial de 30 dias
- `multaPercentual` e `jurosMensalPercentual` são campos do próprio título,
  preenchidos na criação. Default da aplicação (`app.financeiro.multa-padrao`,
  `app.financeiro.juros-mensal-padrao`) quando omitidos. Ficam no título, não só
  na config, porque são **dado do contrato** — mudar a config amanhã não pode
  reescrever o encargo de um título assinado ontem.

**Simplificação deliberada do v1:** pagamentos abatem o valor principal. Encargos
são informativos — calculados sob demanda no `GET` e no aging, nunca gravados.
A amortização contábil correta (encargos primeiro, depois principal) exige
persistir a composição de cada baixa. Marcado no código com
`// ponytail: encargos informativos, não amortizados. Persistir composição da
baixa quando houver requisito contábil.`

### 5.3 Aging report

`GET /api/relatorios/aging?tipo=PAGAR&dataReferencia=2026-08-22`

Agrupa títulos com `saldo > 0` por parceiro e faixa:

| Faixa | Critério |
|---|---|
| `A_VENCER` | `vencimento >= dataReferencia` |
| `D1_30` | 1 a 30 dias de atraso |
| `D31_60` | 31 a 60 |
| `D61_90` | 61 a 90 |
| `D90_MAIS` | mais de 90 |

Uma query com agregação (JPQL com projeção para DTO), não `findAll()` seguido de
laço em memória. Sem coluna de saldo denormalizada:
`// ponytail: aging agrega em query. Materializar saldo se medir lentidão com volume real.`

## 6. API REST

Base: `/api`. Todas as listagens são paginadas (`Pageable`).

### Autenticação
| Método | Rota | Papel | Descrição |
|---|---|---|---|
| POST | `/auth/login` | público | `{login, senha}` → `{token, expiraEm}` |

### Parceiros
| Método | Rota | Papel |
|---|---|---|
| POST | `/parceiros` | ADMIN, FINANCEIRO |
| GET | `/parceiros` | todos (filtros: `tipo`, `nome`) |
| GET | `/parceiros/{id}` | todos |
| PUT | `/parceiros/{id}` | ADMIN, FINANCEIRO |

Sem `DELETE`: parceiro com título é referência histórica. Se surgir a
necessidade, vira desativação, não remoção.

### Títulos
| Método | Rota | Papel |
|---|---|---|
| POST | `/titulos` | ADMIN, FINANCEIRO |
| GET | `/titulos` | todos (filtros: `tipo`, `status`, `parceiroId`, `vencimentoDe`, `vencimentoAte`) |
| GET | `/titulos/{id}` | todos (inclui saldo, encargos e total devido) |
| POST | `/titulos/{id}/pagamentos` | ADMIN, FINANCEIRO |
| GET | `/titulos/{id}/pagamentos` | todos |

Não existe `PUT /titulos/{id}/saldo` nem `PATCH .../status`. Por design.

### Relatórios
| Método | Rota | Papel |
|---|---|---|
| GET | `/relatorios/aging` | todos |

## 7. Segurança

- JWT stateless, **HS256**, segredo em variável de ambiente (`APP_JWT_SECRET`),
  nunca commitado. Expiração ~1h.
- Senhas com `BCryptPasswordEncoder`.
- Filtro `OncePerRequestFilter` valida o token e popula o `SecurityContext`.
- `SessionCreationPolicy.STATELESS`, CSRF desabilitado (API sem cookie de sessão).
- Autorização por papel via `@PreAuthorize` nos controllers.

| Papel | Pode |
|---|---|
| `ADMIN` | Tudo |
| `FINANCEIRO` | Criar/editar parceiros e títulos, registrar pagamentos, ler tudo |
| `LEITURA` | Somente `GET` |

Usuários iniciais criados por migration Flyway com hash BCrypt. Sem CRUD de
usuário no v1 — `// ponytail: usuários via migration. CRUD quando houver mais de
um time usando.`

**Sem refresh token no v1.** Refresh exige armazenamento, rotação e revogação —
é um subsistema inteiro. Adicionar quando houver um front reclamando de sessão
curta.

Rotas liberadas: `/auth/login`, `/swagger-ui/**`, `/v3/api-docs/**`.

## 8. Tratamento de erros

`@RestControllerAdvice` central. Resposta uniforme:

```java
record ApiError(Instant timestamp, int status, String erro,
                String mensagem, String path, List<CampoInvalido> campos) {}
```

| Exceção | HTTP |
|---|---|
| `MethodArgumentNotValidException` (Bean Validation) | 400 |
| `BadCredentialsException` / token inválido | 401 |
| `AccessDeniedException` | 403 |
| `RecursoNaoEncontradoException` | 404 |
| `OptimisticLockingFailureException` | 409 |
| `RegraDeNegocioException` | 422 |
| Não tratada | 500 (log completo, mensagem genérica ao cliente) |

Mensagens de erro nunca vazam stack trace nem SQL para o cliente.

## 9. Testes

A regra: teste onde mora o risco, não onde é fácil escrever.

| Camada | Ferramenta | O que cobre |
|---|---|---|
| `Titulo` (entidade) | JUnit 5 puro, **sem Spring** | Invariantes: pagamento acima do saldo, valor negativo, transição de status, título quitado |
| Cálculo de encargos | JUnit 5 puro, `@ParameterizedTest` | Vencimento hoje (zero encargo), 1 dia, 45 dias, saldo zero, arredondamento |
| `TituloService` | Mockito | Orquestração e tradução de erros, com repositório mockado |
| Aging | **Testcontainers** (Postgres real) | A query de agregação e as bordas das faixas |
| Segurança | `@SpringBootTest` + MockMvc | 401 sem token, 403 com papel errado, 200 com papel certo |

**Sem H2.** O dialeto diverge do Postgres exatamente na agregação e nas funções
de data que o aging usa — um teste verde no H2 e vermelho em produção é pior que
teste nenhum. Docker já é pré-requisito para rodar o projeto, então Testcontainers
não adiciona dependência de ambiente.

Os testes de entidade rodam em milissegundos e cobrem a maior parte do risco:
é lá que está a regra de dinheiro.

## 10. Infraestrutura

```
docker-compose.yml     Postgres 16, volume nomeado, porta 5432
src/main/resources/db/migration/
  V1__usuarios.sql
  V2__parceiros.sql
  V3__titulos_pagamentos.sql
  V4__seed_usuarios.sql
```

Subir em dois comandos:

```bash
docker compose up -d
./mvnw spring-boot:run
```

`application.yml` com perfis: `default` (dev, Postgres do compose) e `test`
(Testcontainers). Segredo JWT e senha do banco por variável de ambiente, com
`.env.example` versionado e `.env` no `.gitignore`.

## 11. Estrutura de pacotes

Package-by-feature: cada pasta é uma unidade compreensível sozinha.

```
financialexplore.com.demo/
├── parceiro/     Parceiro, ParceiroController/Service/Repository, DTOs
├── titulo/       Titulo, Pagamento, StatusTitulo, TipoTitulo,
│                 TituloController/Service/Repository, CalculadoraEncargos, DTOs
├── relatorio/    AgingController, AgingService, AgingRepository, FaixaAging
├── auth/         Usuario, Papel, JwtService, JwtAuthFilter, SecurityConfig,
│                 AuthController, UsuarioRepository
└── shared/       GlobalExceptionHandler, ApiError, exceções de domínio, OpenApiConfig
```

Nenhuma interface com implementação única. `TituloService` é uma classe; vira
interface no dia em que existir uma segunda implementação.

## 12. Critérios de aceite

O v1 está pronto quando:

1. `./mvnw clean verify` passa, com todos os testes verdes
2. `docker compose up -d && ./mvnw spring-boot:run` sobe a aplicação do zero
3. Swagger UI responde em `/swagger-ui.html` com todos os endpoints documentados
4. `POST /auth/login` devolve JWT válido; chamada sem token responde 401
5. Usuário `LEITURA` recebe 403 ao tentar `POST /titulos`
6. Título de R$ 10.000 com pagamentos de 3.000 e 4.000 tem saldo 3.000 e status
   `PARCIALMENTE_PAGO`
7. Pagamento de valor acima do saldo responde 422 e **não** grava nada
8. Título vencido há 45 dias com 2% de multa e 1% ao mês devolve encargos
   corretos e arredondados a 2 casas
9. Aging classifica corretamente nas bordas exatas: 30, 31, 60, 61, 90 e 91 dias
10. Nenhum `double` no código de produção; nenhum endpoint escreve saldo ou status

## 13. Riscos conhecidos

| Risco | Mitigação |
|---|---|
| Arredondamento acumulado em juros pro rata | Escala e `RoundingMode` explícitos; teste parametrizado nas bordas |
| Duas baixas simultâneas | `@Version` + tradução para 409 |
| Segredo JWT vazando no repositório | Variável de ambiente, `.env` no `.gitignore`, `.env.example` sem valor real |
| Aging lento com volume alto | Agregação em query; índice em `vencimento` e `parceiro_id`; medir antes de denormalizar |
