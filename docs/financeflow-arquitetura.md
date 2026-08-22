# FinanceFlow — Architecture Plan

**Data:** 2026-08-22
**Status:** proposta, aguardando aprovação
**Autor:** Josué + revisão de arquitetura
**Documentos relacionados:**
- `docs/superpowers/specs/2026-08-22-ap-ar-design.md` — design detalhado do núcleo AP/AR
- `docs/superpowers/plans/2026-08-22-ap-ar-v1.md` — plano de implementação do núcleo (10 tasks)

> Este documento é o mapa do sistema inteiro. O design AP/AR já aprovado é o
> **núcleo** dele — não é substituído, é incorporado. Onde este documento e o
> spec AP/AR falam da mesma coisa, o spec é a fonte da verdade detalhada.

---

## 0. Recorte de escopo (leia antes de tudo)

O pedido original lista 12 capacidades: autenticação, autorização, clientes,
contas financeiras, receitas, despesas, transferências, categorias, faturas,
dashboard, relatórios e auditoria.

Construir as 12 em paralelo produz **12 CRUDs rasos**. O que faz um projeto de
portfólio passar numa entrevista técnica não é a quantidade de telas — é ter
**um lugar onde o domínio é difícil e você resolveu direito**. Esse lugar aqui
é o dinheiro: saldo, baixa parcial, encargos, concorrência, aging.

Por isso o FinanceFlow é planejado em **três anéis**:

| Anel | Módulos | Quando |
|---|---|---|
| **Núcleo** | auth, parceiro, titulo (AP/AR), relatório de aging | v1 — já especificado e planejado |
| **Caixa** | conta financeira, movimento, transferência, categoria | v2 |
| **Comercial e visão** | fatura, dashboard, auditoria explícita, frontend Angular | v3 |

Cada anel é entregável e demonstrável sozinho. Você nunca fica com meio sistema.

**Risco número um do projeto:** começar pelo anel 3 (dashboard e Angular são os
mais visíveis) e nunca terminar o anel 1. O plano abaixo é desenhado para tornar
isso difícil.

---

## 1. Visão geral da arquitetura

### 1.1 Arquitetura escolhida

**Modular monolith, package-by-feature, com camadas dentro de cada módulo.**

Um único deployable (um `.jar`, um banco), dividido internamente em módulos de
negócio com fronteiras explícitas. Dentro de cada módulo, quatro camadas com
direção de dependência fixa.

### 1.2 Por que essa e não "Clean Architecture de manual"

A Clean Architecture canônica pediria quatro pastas no topo:

```
domain/  application/  infrastructure/  interfaces/
```

Não vamos usar essa forma, e a razão importa numa entrevista:

- **A forma canônica otimiza para trocar de infraestrutura.** Repositório como
  interface no `domain`, implementação JPA na `infrastructure`, mapper de ida e
  volta. Isso compra a liberdade de trocar Postgres por Mongo sem tocar no
  domínio. Nós não vamos trocar. Nunca. O custo é real (3 arquivos onde caberia
  1) e o benefício é hipotético.
- **Package-by-layer espalha uma feature.** Mexer em "baixa de título" abriria
  `domain/Titulo`, `application/TituloService`, `infrastructure/TituloRepositoryJpa`,
  `interfaces/TituloController` — quatro pastas distantes. Package-by-feature
  coloca a feature inteira numa pasta só: uma unidade que se entende sozinha e
  se deleta sozinha.

**O que a gente mantém da Clean Architecture é o que ela tem de essencial: a
regra de dependência.** As dependências apontam para dentro, em direção ao
domínio, e o domínio não conhece ninguém.

Concretamente, o teste é: `Titulo.java` compila e é testável sem Spring, sem
HTTP, sem banco. `TituloTest` roda em milissegundos com JUnit puro. Se um dia
uma anotação de framework precisar aparecer dentro de um método de negócio,
a regra foi quebrada.

> Se você preferir a forma canônica (é uma escolha defensável, e alguns
> entrevistadores procuram exatamente por ela), me avise. O custo é ~40% mais
> arquivos e um mapper por entidade; o benefício é reconhecimento imediato do
> padrão. Minha recomendação continua sendo a de cima, **e saber explicar por
> que você não usou a outra vale mais do que tê-la usado.**

### 1.3 Por que monolito e não microservices

- Não existe fronteira de escala independente aqui: título, pagamento e conta
  são gravados na **mesma transação**. Separar em serviços transformaria um
  `@Transactional` em saga distribuída, com compensação e consistência
  eventual — para um sistema que roda numa máquina só.
- Microservices trocam complexidade de código por complexidade operacional
  (rede, observabilidade distribuída, versionamento de contrato, deploy
  coordenado). Esse trade só compensa com times independentes. Aqui há um dev.
- Os módulos abaixo são desenhados com fronteiras limpas. Se um dia um deles
  precisar sair, ele sai. Essa é a promessa do modular monolith: **a opção de
  extrair depois, sem o custo de ter extraído antes.**

### 1.4 Responsabilidades de cada camada

De fora para dentro:

| Camada | Pacote | Responsabilidade | O que NÃO pode fazer |
|---|---|---|---|
| **Web** | `<modulo>.web` (ou raiz do módulo) | Traduzir HTTP ↔ objeto Java. `@RestController`, DTOs de request/response, `@Valid`, `@PreAuthorize`, códigos HTTP | Conter regra de negócio. Acessar repositório. Expor entidade JPA |
| **Application** | `<modulo>.service` | Orquestrar o caso de uso. Fronteira transacional (`@Transactional`). Carregar agregado, chamar o método de negócio, persistir, traduzir exceção de domínio | Calcular dinheiro. Conhecer `HttpServletRequest` |
| **Domain** | `<modulo>.domain` | A regra. Entidades com métodos de negócio, value objects, enums, calculadoras puras. Guarda as invariantes | Conhecer Spring, HTTP, JSON. Ter setter que quebre invariante |
| **Persistence** | `<modulo>.repository` | Interfaces Spring Data, queries JPQL, projeções para DTO de leitura | Conter regra. Retornar entidade para o controller |

Duas observações que valem entrevista:

1. **A entidade JPA é o modelo de domínio.** Não há "entidade de domínio" +
   "entidade de persistência" + mapper. `@Entity` é uma anotação de metadados;
   ela não impõe comportamento nem obriga setter. O que impõe setter é o
   programador. Um modelo duplicado custaria dois arquivos e um mapper por
   agregado, em troca de pureza que não muda o comportamento em runtime.
   `// ponytail: modelo único. Separar se JPA começar a distorcer o domínio.`
2. **Nenhuma interface com implementação única.** `TituloService` é uma classe.
   `ITituloService` + `TituloServiceImpl` é cerimônia sem ganho: não desacopla
   (o único cliente é o controller, que muda junto), não ajuda a testar (Mockito
   mocka classe desde sempre). Vira interface no dia em que existir a segunda
   implementação.

### 1.5 Fluxo de uma requisição

`POST /api/titulos/{id}/pagamentos` com `{"valor": 3000.00, "dataPagamento": "2026-08-22"}`:

```
1.  HTTP request
      ↓
2.  SecurityFilterChain
      ├─ JwtAuthFilter (OncePerRequestFilter)
      │    lê Authorization: Bearer <token>
      │    valida assinatura + expiração
      │    popula SecurityContextHolder com Authentication (papel + permissões)
      │    token ausente/inválido → 401 (nada abaixo executa)
      ↓
3.  DispatcherServlet → HandlerMapping → TituloController.registrarPagamento
      ↓
4.  @PreAuthorize("hasAuthority('TITULO_BAIXAR')")
      falha → AccessDeniedException → 403
      ↓
5.  Jackson desserializa o corpo em RegistrarPagamentoRequest (record)
    Bean Validation (@Valid): @NotNull, @Positive, @PastOrPresent
      falha → MethodArgumentNotValidException → 400 com lista de campos
      ↓
6.  Controller chama TituloService.registrarPagamento(id, request)
      ↓
7.  @Transactional ABRE  ─────────────────────────────────┐
      ↓                                                    │
8.  TituloRepository.findById(id)                          │
      vazio → RecursoNaoEncontradoException → 404          │
      ↓                                                    │
9.  titulo.registrarPagamento(valor, data)   ← A REGRA     │
      valida saldo, valor, status                          │
      cria Pagamento, recalcula status                     │
      violação → RegraDeNegocioException → 422             │
      ↓                                                    │
10. flush: UPDATE titulo SET ... WHERE id=? AND version=?  │
      0 linhas → OptimisticLockingFailureException → 409   │
      INSERT INTO pagamento ...                            │
      INSERT INTO registro_auditoria ...                   │
      ↓                                                    │
11. @Transactional COMMIT ────────────────────────────────┘
      ↓
12. Service monta TituloResponse (record) a partir da entidade
      ↓
13. Jackson serializa → 200 OK
```

Se qualquer exceção escapar, o `GlobalExceptionHandler` (`@RestControllerAdvice`)
captura e devolve `ApiError` — a transação já sofreu rollback antes disso.

**Ponto crítico do fluxo:** o passo 9 é a única linha que decide sobre dinheiro.
Ela vive numa classe sem framework, testável em milissegundos. Todo o resto é
encanamento.

### 1.6 Dependências entre camadas e entre módulos

**Dentro do módulo** (setas = "depende de"):

```
web  ──→  service  ──→  domain
                └──→  repository ──→ domain
```

`domain` não tem seta saindo. Essa é a regra de dependência da Clean
Architecture, cumprida sem precisar das quatro pastas.

**Entre módulos**, uma regra só:

> Um módulo pode depender do **service e dos DTOs** de outro módulo.
> Nunca do repositório, nunca da entidade.

Exemplo: `fatura` precisa criar um título ao ser emitida. Ela chama
`TituloService.criar(...)` com um DTO. Ela **não** injeta `TituloRepository`
nem toca em `Titulo` diretamente. É isso que mantém a fronteira real em vez de
decorativa — e é o que permitiria extrair `titulo` para um serviço próprio um dia.

`shared` é o kernel comum (tratamento de erro, auditoria base, exceções). Todo
mundo pode depender dele; ele não depende de ninguém.

`// ponytail: fronteira por convenção. Teste ArchUnit no dia em que alguém furar.`

---

## 2. Estrutura de diretórios

### 2.1 Repositório

```
financeflow/
├── docs/
│   ├── financeflow-arquitetura.md          ← este documento
│   └── superpowers/{specs,plans}/          ← design e plano do núcleo AP/AR
├── backend/                                 (hoje na raiz; mover na FASE 11)
│   ├── pom.xml
│   ├── Dockerfile
│   └── src/{main,test}/...
├── frontend/                                (FASE 13)
├── docker-compose.yml
├── .env.example
└── .github/workflows/ci.yml
```

> **Decisão:** hoje o backend está na raiz (veio do Initializr). Mover para
> `backend/` só quando o frontend existir — mover antes é churn sem ganho.

### 2.2 Backend — pacotes

```
financialexplore.com.demo/
├── FinanceFlowApplication.java
│
├── shared/                          KERNEL — todos dependem, não depende de ninguém
│   ├── ApiError.java                     record de erro padronizado
│   ├── GlobalExceptionHandler.java       @RestControllerAdvice
│   ├── RecursoNaoEncontradoException.java
│   ├── RegraDeNegocioException.java
│   ├── EntidadeAuditavel.java            @MappedSuperclass: criado_em/por, atualizado_em/por
│   ├── AuditorAwareImpl.java             quem é o usuário logado (SecurityContext)
│   ├── CorrelationIdFilter.java          MDC para log rastreável
│   └── OpenApiConfig.java
│
├── auth/                            ANEL 1
│   ├── Usuario.java  Papel.java  Permissao.java
│   ├── JwtService.java  JwtAuthFilter.java  SecurityConfig.java
│   ├── AuthController.java  UsuarioRepository.java
│   └── dto/  LoginRequest, LoginResponse
│
├── parceiro/                        ANEL 1 — "clientes" do pedido original
│   ├── Parceiro.java  TipoParceiro.java  Documento.java (VO)
│   ├── ParceiroController/Service/Repository.java
│   └── dto/
│
├── titulo/                          ANEL 1 — o coração
│   ├── domain/  Titulo, Pagamento, StatusTitulo, TipoTitulo,
│   │            CalculadoraEncargos, EncargosCalculados
│   ├── TituloController/Service/Repository.java
│   └── dto/
│
├── categoria/                       ANEL 2
├── caixa/                           ANEL 2 — contas, movimentos, transferências
│   ├── domain/  ContaFinanceira, Movimento, TipoMovimento, TipoConta
│   ├── ContaController/Service/Repository.java
│   ├── TransferenciaService.java
│   └── dto/
│
├── fatura/                          ANEL 3
├── relatorio/                       aging (anel 1), dashboard e fluxo (anel 3)
└── auditoria/                       ANEL 3 — trilha explícita
```

**Por que `parceiro` e não `cliente`:** o mesmo cadastro serve para quem te paga
e para quem você paga, com os mesmos campos e as mesmas validações. Duas
entidades `Cliente` e `Fornecedor` idênticas exigiriam duplicar validação de
documento, busca e paginação — e a empresa que é as duas coisas (comum) viraria
dois cadastros do mesmo CNPJ. Um `Parceiro` com `TipoParceiro` resolve.

**Por que `titulo` e não `receita` + `despesa`:** ver §3.2. É a decisão mais
importante do modelo.

---

## 3. Domínio

### 3.1 Mapa dos agregados

Um **agregado** é a unidade de consistência: um objeto raiz que garante as
invariantes de tudo que está dentro dele, e a menor coisa que se carrega e
salva junto.

```
Usuario (raiz)                       autenticação e autorização
Parceiro (raiz)                      cliente e/ou fornecedor
Categoria (raiz)                     classificação de receita/despesa

Titulo (raiz)  ──contém──>  Pagamento          regime de COMPETÊNCIA
ContaFinanceira (raiz) ──contém──> Movimento   regime de CAIXA
Fatura (raiz)  ──contém──>  ItemFatura         documento comercial
RegistroAuditoria (raiz)                       append-only
```

Regra: referência **entre** agregados é por id, não por objeto navegável em
cascata. `Titulo` referencia `Parceiro` (é um `@ManyToOne`, ok — leitura), mas
salvar um título nunca salva um parceiro. Um agregado é salvo por vez.

### 3.2 A decisão central: competência vs. caixa

O pedido lista "receitas", "despesas" e "transferências" como se fossem três
entidades. Não são. Modelá-las assim produz tabelas quase idênticas e um bug
garantido: uma despesa paga apareceria duas vezes (uma como despesa, outra como
saída de caixa).

O que existe de verdade são **dois regimes**, e todo sistema financeiro sério
separa os dois:

| | **Competência** — `Titulo` | **Caixa** — `Movimento` |
|---|---|---|
| Pergunta que responde | O que eu **devo** / o que me **devem**? | O que **entrou** / **saiu** da conta? |
| Quando nasce | Quando o compromisso é assumido | Quando o dinheiro se move |
| Receita | `Titulo(tipo=RECEBER)` | `Movimento(tipo=CREDITO)` |
| Despesa | `Titulo(tipo=PAGAR)` | `Movimento(tipo=DEBITO)` |
| Relatório típico | Aging, contas a vencer | Extrato, saldo, fluxo de caixa |

Uma venda a prazo cria um `Titulo(RECEBER)` hoje e um `Movimento(CREDITO)`
daqui a 30 dias, quando o cliente paga. São fatos diferentes, em datas
diferentes, e ambos são verdade.

**Como os dois se ligam:** registrar um `Pagamento` num título **pode** gerar
um `Movimento` na conta escolhida, na mesma transação.

> **Decisão do v1:** o vínculo `Pagamento → Movimento` fica **fora** do anel 1.
> No v1 o pagamento é só a baixa do título. O `contaId` entra no request de
> pagamento na FASE 12, quando o módulo caixa existir. Isso mantém o anel 1
> entregável sozinho.
> `// ponytail: pagamento sem lançamento em conta no v1. Ligar quando caixa existir.`

**Transferência não é um terceiro tipo.** É um par de movimentos na mesma
transação: `DEBITO` na origem e `CREDITO` no destino, mesmo valor, ligados por
um `transferencia_id` comum. Invariante: a soma dos dois é zero — dinheiro não
é criado nem destruído numa transferência, só muda de lugar. Modelar como
entidade própria com `contaOrigem`/`contaDestino` faria o extrato de cada conta
precisar de um `UNION` entre duas tabelas para sempre.

### 3.3 Entidades

#### `Usuario` (anel 1)
`id, login (unique), senhaHash, nome, papel, ativo`
Regras: senha nunca em texto puro nem em log; `senhaHash` nunca serializado
num response; usuário inativo não autentica.

#### `Parceiro` (anel 1)
`id, nome, documento (VO), tipo, email, telefone, ativo`
Regras: documento único por empresa; parceiro com título **não é deletado**,
é desativado (é referência histórica).

#### `Titulo` (anel 1) — raiz
`id, tipo, parceiro, categoria?, numeroDocumento, valorOriginal, emissao,
vencimento, status, multaPercentual, jurosMensalPercentual, @Version`

Comportamento exposto (não setters):
```java
void registrarPagamento(BigDecimal valor, LocalDate data)
BigDecimal saldo()
EncargosCalculados encargos(LocalDate dataReferencia)
boolean vencido(LocalDate dataReferencia)
```

Invariantes garantidas pela classe (detalhe completo no spec AP/AR §3.2):
1. `saldo() == valorOriginal - soma(pagamentos)`, sempre, por construção
2. Nunca aceita pagamento que deixe saldo negativo
3. Nunca aceita pagamento de valor ≤ 0
4. `status` é derivado, nunca atribuído de fora
5. Título quitado não aceita mais pagamento

`VENCIDO` **não** é status persistido: é `vencimento < data && saldo > 0`,
função da data de consulta. Persistir exigiria job noturno que erra em fuso e
falha em silêncio.

#### `Pagamento` (anel 1) — dentro de `Titulo`
`id, titulo, valor, dataPagamento, observacao, contaFinanceira? (anel 2)`
Criado só por `Titulo.registrarPagamento`. Imutável depois de criado — estorno
está fora do escopo justamente porque exigiria mutabilidade e regra de reversão.

#### `Categoria` (anel 2)
`id, nome, tipo (RECEITA|DESPESA), ativa`
Plana, sem hierarquia. `// ponytail: categoria plana. Árvore quando alguém pedir subcategoria.`

#### `ContaFinanceira` (anel 2) — raiz
`id, nome, tipo (CORRENTE|POUPANCA|CAIXA|CARTAO), banco?, agencia?, numero?,
saldoInicial, saldoAtual, ativa, @Version`

```java
Movimento creditar(BigDecimal valor, LocalDate data, String descricao, Categoria c)
Movimento debitar (BigDecimal valor, LocalDate data, String descricao, Categoria c)
```

**Decisão: `saldoAtual` é materializado** (coluna, atualizada na mesma transação
do movimento) — diferente do `Titulo`, cujo saldo é calculado.

Por que o tratamento diferente, sendo o mesmo tipo de problema? Porque o perfil
de acesso é oposto:

| | `Titulo.saldo()` | `ContaFinanceira.saldoAtual` |
|---|---|---|
| Filhos por raiz | dezenas de pagamentos | milhares de movimentos, crescendo para sempre |
| Frequência de leitura | ao abrir o título | em toda tela, toda listagem, o dashboard inteiro |
| Custo de calcular | trivial | soma de tabela que só cresce |

Materializar tem um preço: o campo pode divergir da soma dos movimentos. O
preço é pago com **um teste de reconciliação** (`saldoAtual == saldoInicial +
soma(movimentos)`) rodando depois de cada cenário de caixa, mais `@Version`
para serializar escritas concorrentes.

Saber explicar *por que dois problemas parecidos receberam soluções opostas* é
exatamente o tipo de resposta que separa "usei JPA" de "entendo o trade-off".

#### `Movimento` (anel 2) — dentro de `ContaFinanceira`
`id, conta, tipo (CREDITO|DEBITO), valor, data, descricao, categoria?,
pagamentoId?, transferenciaId?, criadoEm`
**Append-only.** Não se edita nem se apaga movimento — erro se corrige com
movimento contrário. É o que torna o extrato confiável.

#### `Fatura` (anel 3) — raiz
`id, numero, parceiro, dataEmissao, dataVencimento, status, observacao, tituloId?`
Contém `ItemFatura(descricao, quantidade, valorUnitario)`.

Regras:
- `valorTotal = soma(quantidade * valorUnitario)` — calculado, nunca digitado
- `RASCUNHO` é editável; `EMITIDA` não é
- **Emitir gera um `Titulo(RECEBER)`** via `TituloService`, na mesma transação
- Cancelar só é possível se o título gerado não tiver pagamento

Por que fatura e título são separados: fatura é o **documento comercial** (o que
foi vendido, com itens); título é a **obrigação financeira** (quanto, para quando).
Um título pode existir sem fatura (uma conta de luz). Fundir os dois obrigaria
todo título a ter itens.

#### `RegistroAuditoria` (anel 3) — raiz, append-only
Ver §4.5.

### 3.4 Value objects

Value object = definido pelo valor, sem identidade, **imutável**. Em Java 21,
`record`. Usar VO onde há regra de formação, para que o dado inválido não
consiga existir.

| VO | Conteúdo | Por que é VO |
|---|---|---|
| `Documento` | `String valor, TipoDocumento tipo` | Valida CPF/CNPJ no construtor compacto. Um `Documento` que existe é válido — não há como esquecer de validar |
| `EncargosCalculados` | `BigDecimal multa, juros, totalDevido; int diasAtraso` | Resultado de cálculo, não tem identidade. Retornado, nunca persistido |
| `Periodo` | `LocalDate inicio, fim` | Valida `inicio <= fim` uma vez, para todos os relatórios |

**Sobre um VO `Dinheiro`:** seria a escolha canônica (encapsularia escala e
`RoundingMode`). Não vamos criar no v1: `BigDecimal` já força a decisão de
arredondamento (divisão sem escala lança `ArithmeticException`), e um wrapper
adicionaria `.valor()` em todo lugar sem impedir nenhum bug novo.
`// ponytail: BigDecimal direto. Criar VO Dinheiro se aritmética vazar para fora do domínio.`

Regra absoluta: **`double` é proibido no projeto inteiro.** `0.1 + 0.2 != 0.3`
em ponto flutuante binário; num sistema financeiro isso é centavo perdido.
Postgres: `NUMERIC(19,2)`.

### 3.5 Enums

| Enum | Valores |
|---|---|
| `Papel` | `ADMIN`, `FINANCEIRO`, `LEITURA` |
| `Permissao` | `PARCEIRO_ESCREVER`, `TITULO_ESCREVER`, `TITULO_BAIXAR`, `CONTA_ESCREVER`, `TRANSFERENCIA_EXECUTAR`, `FATURA_EMITIR`, `AUDITORIA_LER`, `LER` |
| `TipoParceiro` | `CLIENTE`, `FORNECEDOR`, `AMBOS` |
| `TipoTitulo` | `PAGAR`, `RECEBER` |
| `StatusTitulo` | `ABERTO`, `PARCIALMENTE_PAGO`, `QUITADO` |
| `TipoConta` | `CORRENTE`, `POUPANCA`, `CAIXA`, `CARTAO` |
| `TipoMovimento` | `CREDITO`, `DEBITO` |
| `TipoCategoria` | `RECEITA`, `DESPESA` |
| `StatusFatura` | `RASCUNHO`, `EMITIDA`, `CANCELADA` |
| `FaixaAging` | `A_VENCER`, `D1_30`, `D31_60`, `D61_90`, `D90_MAIS` |
| `AcaoAuditoria` | `LOGIN`, `LOGIN_FALHOU`, `PAGAMENTO_REGISTRADO`, `TRANSFERENCIA`, `FATURA_EMITIDA`, `FATURA_CANCELADA`, `PAPEL_ALTERADO` |

Enums são persistidos como `@Enumerated(EnumType.STRING)`. **Nunca `ORDINAL`** —
inserir um valor no meio do enum reescreveria o significado de todas as linhas
já gravadas, silenciosamente.

### 3.6 Máquina de estados do `Titulo`

```
             registrarPagamento (parcial)
   ABERTO ─────────────────────────────> PARCIALMENTE_PAGO
      │                                       │
      │ registrarPagamento (total)            │ registrarPagamento (total)
      └──────────────> QUITADO <──────────────┘
```
`QUITADO` é terminal no v1 (sem estorno).

### 3.7 Regras de negócio consolidadas

**Baixa de título** (spec AP/AR §5.1)
- `valor <= 0` → **400** (validação de entrada)
- `valor > saldo()` → **422** (regra de negócio)
- título `QUITADO` → **422**
- `dataPagamento` futura → **400**

**Encargos por atraso** (spec §5.2) — calculados na consulta, nunca persistidos:
```
diasAtraso = dias(vencimento → dataReferencia)
se diasAtraso <= 0 ou saldo == 0 → multa = 0, juros = 0
senão:
  multa = saldo * multaPercentual/100                      (uma vez)
  juros = saldo * jurosMensalPercentual/100 / 30 * dias    (pro rata, mês comercial)
totalDevido = saldo + multa + juros
```
Escala 10 no intermediário, `HALF_UP` para 2 casas no resultado. Os percentuais
ficam **no título**, não só na config: são dado do contrato, e mudar a config
amanhã não pode reescrever o encargo de um título assinado ontem.

**Transferência** (anel 2)
- origem ≠ destino, valor > 0, ambas as contas ativas
- gera exatamente 2 movimentos, mesma transação, mesmo `transferenciaId`
- soma dos dois movimentos = 0
- saldo negativo é **permitido** (conta corrente tem limite) e **registrado**;
  bloquear seria inventar uma regra que o cliente não pediu

**Fatura** (anel 3) — ver §3.3.

### 3.8 Relacionamentos e cardinalidades

```
Usuario           1 ──< N  RegistroAuditoria
Parceiro          1 ──< N  Titulo
Parceiro          1 ──< N  Fatura
Categoria         1 ──< N  Titulo        (opcional)
Categoria         1 ──< N  Movimento     (opcional)
Titulo            1 ──< N  Pagamento     (composição — cascade, orphanRemoval)
Titulo            1 ──1    Fatura        (opcional, 1:0..1)
Fatura            1 ──< N  ItemFatura    (composição)
ContaFinanceira   1 ──< N  Movimento     (append-only)
Pagamento         1 ──1    Movimento     (opcional, anel 2)
```

**Todo `@ManyToOne` é `FetchType.LAZY`.** O default do JPA para `@ManyToOne` é
`EAGER`, e ele é uma armadilha: listar 50 títulos dispara 50 selects de parceiro
(problema N+1). Onde a listagem precisa do nome do parceiro, usa-se `JOIN FETCH`
ou projeção para DTO — explícito, no lugar onde a necessidade existe.

---

## 4. Banco de dados (PostgreSQL 16)

### 4.1 Princípios

1. **Flyway com `ddl-auto=validate`.** O schema é SQL versionado; o Hibernate
   só confere se o mapeamento bate. `ddl-auto=update` é o caminho mais curto
   para perder uma coluna em produção sem ninguém notar.
2. **Constraint no banco, não só na aplicação.** `NOT NULL`, `CHECK`, `UNIQUE`
   e FK são a última linha de defesa: valem para o script de migração, para o
   DBA de plantão e para o bug que passou pela validação.
3. `NUMERIC(19,2)` para dinheiro. `TIMESTAMPTZ` para instantes, `DATE` para datas
   de negócio (vencimento é um dia do calendário, não um instante com fuso).
4. Chave: `BIGINT GENERATED ALWAYS AS IDENTITY`. Sequencial, indexável, compacto.
   UUID só faria sentido com geração distribuída de id — não é o caso.

### 4.2 ERD textual

```
┌────────────────┐          ┌──────────────────────┐
│    usuario     │─────────<│  registro_auditoria  │
│ PK id          │  1     N │ PK id                │
│ UQ login       │          │ FK usuario_id        │
│    senha_hash  │          │    acao / entidade   │
│    papel       │          │    entidade_id       │
│    ativo       │          │    detalhes JSONB    │
└────────────────┘          │    ocorrido_em       │
                            └──────────────────────┘

┌────────────────┐          ┌──────────────────────┐        ┌──────────────┐
│    parceiro    │─────────<│       titulo         │>───────│  categoria   │
│ PK id          │  1     N │ PK id                │ N    1 │ PK id        │
│ UQ documento   │          │ FK parceiro_id       │        │ UQ nome,tipo │
│    nome        │          │ FK categoria_id NULL │        │    tipo      │
│    tipo        │          │    tipo PAGAR/RECEBER│        │    ativa     │
│    ativo       │          │    numero_documento  │        └──────────────┘
└───────┬────────┘          │    valor_original    │               ^
        │ 1                 │    emissao/vencimento│               │ N
        │                   │    status            │               │
        │ N                 │    multa_percentual  │        ┌──────┴───────┐
┌───────┴────────┐          │    juros_mensal_perc │        │  movimento   │
│     fatura     │          │    version           │        │ PK id        │
│ PK id          │          └──────────┬───────────┘        │ FK conta_id  │
│ UQ numero      │            1        │                    │ FK categoria │
│ FK parceiro_id │                     │ N                  │ FK pagto_id ○│
│ FK titulo_id  ○│────────────────────>│             ┌─────>│    tipo C/D  │
│    status      │  1:0..1  ┌──────────┴───────────┐ │      │    valor     │
│    emissao     │          │      pagamento       │ │0..1  │    data      │
└───────┬────────┘          │ PK id                │─┘      │ transf_id  ○ │
        │ 1                 │ FK titulo_id         │        └──────┬───────┘
        │                   │ FK conta_id      ○   │               │ N
        │ N                 │    valor             │               │
┌───────┴────────┐          │    data_pagamento    │               │ 1
│  item_fatura   │          └──────────────────────┘        ┌──────┴────────────┐
│ PK id          │                                          │ conta_financeira  │
│ FK fatura_id   │                                          │ PK id             │
│    descricao   │                                          │ UQ nome           │
│    quantidade  │                                          │    tipo           │
│    valor_unit  │                                          │    saldo_inicial  │
└────────────────┘                                          │    saldo_atual    │
                                                            │    version        │
   ○ = FK opcional (nullable)                               └───────────────────┘
```

### 4.3 Tabelas

Toda tabela herda quatro colunas de auditoria (§4.5):
`criado_em TIMESTAMPTZ NOT NULL`, `criado_por VARCHAR(60)`,
`atualizado_em TIMESTAMPTZ`, `atualizado_por VARCHAR(60)`.
Exceções append-only (`pagamento`, `movimento`, `registro_auditoria`) só têm
`criado_em`/`criado_por` — não existe atualização para registrar.

**`usuario`** — PK `id`. `UNIQUE(login)`. `papel` CHECK IN (ADMIN, FINANCEIRO, LEITURA).
`ativo BOOLEAN NOT NULL DEFAULT true`.

**`parceiro`** — PK `id`. `UNIQUE(documento)`. `tipo` CHECK IN (CLIENTE, FORNECEDOR, AMBOS).
Índice: `idx_parceiro_nome (lower(nome))` — a busca por nome é `ILIKE`, e sem
índice funcional ela vira full scan.

**`categoria`** — PK `id`. `UNIQUE(nome, tipo)`. `tipo` CHECK IN (RECEITA, DESPESA).

**`titulo`** — PK `id`.
- FK `parceiro_id` → `parceiro(id)` `ON DELETE RESTRICT` (histórico não some)
- FK `categoria_id` → `categoria(id)` NULL
- CHECK `valor_original > 0`
- CHECK `vencimento >= emissao`
- CHECK `multa_percentual >= 0 AND juros_mensal_percentual >= 0`
- `version BIGINT NOT NULL DEFAULT 0` (lock otimista)
- `UNIQUE(parceiro_id, tipo, numero_documento)` — impede lançar a mesma nota duas vezes
- Índices:
  - `idx_titulo_vencimento (vencimento) WHERE status <> 'QUITADO'` — parcial;
    o aging e o "a vencer" só olham título aberto, e o índice parcial não carrega
    os quitados, que são a maioria com o tempo
  - `idx_titulo_parceiro_status (parceiro_id, status)`
  - `idx_titulo_tipo_venc (tipo, vencimento)`

**`pagamento`** — PK `id`.
- FK `titulo_id` → `titulo(id)` `ON DELETE CASCADE` (composição)
- FK `conta_id` → `conta_financeira(id)` NULL (anel 2)
- CHECK `valor > 0`
- Índice `idx_pagamento_titulo (titulo_id)`

**`conta_financeira`** — PK `id`. `UNIQUE(nome)`. `tipo` CHECK.
`saldo_inicial NUMERIC(19,2) NOT NULL DEFAULT 0`, `saldo_atual` idem, `version`.

**`movimento`** — PK `id`.
- FK `conta_id` → `conta_financeira(id)` RESTRICT
- FK `categoria_id` NULL, FK `pagamento_id` NULL
- `tipo` CHECK IN (CREDITO, DEBITO); CHECK `valor > 0`
  (o sinal está no tipo, não no valor — valor negativo com tipo CREDITO seria
  um estado ambíguo que ninguém consegue interpretar depois)
- `transferencia_id UUID NULL` — agrupa o par
- Índices: `idx_movimento_conta_data (conta_id, data DESC)` (extrato),
  `idx_movimento_transferencia (transferencia_id) WHERE transferencia_id IS NOT NULL`

**`fatura`** — PK `id`. `UNIQUE(numero)`. FK `parceiro_id` RESTRICT,
FK `titulo_id` NULL UNIQUE (1:0..1). `status` CHECK.

**`item_fatura`** — PK `id`. FK `fatura_id` CASCADE.
CHECK `quantidade > 0 AND valor_unitario >= 0`.

**`registro_auditoria`** — PK `id`. FK `usuario_id` RESTRICT.
`acao VARCHAR(40) NOT NULL`, `entidade VARCHAR(40)`, `entidade_id BIGINT`,
`detalhes JSONB`, `ip VARCHAR(45)`, `ocorrido_em TIMESTAMPTZ NOT NULL`.
Índices: `(ocorrido_em DESC)`, `(entidade, entidade_id)`, `(usuario_id, ocorrido_em DESC)`.

### 4.4 Migrations

```
V1__usuario.sql
V2__parceiro.sql
V3__titulo_pagamento.sql
V4__seed_usuarios.sql          hashes BCrypt gerados, nunca senha em texto
V5__categoria.sql
V6__conta_movimento.sql
V7__fatura.sql
V8__registro_auditoria.sql
```

Migration é **imutável depois de aplicada**. Correção é `V9__`, nunca editar a
`V3__` — o Flyway guarda o checksum e falha se o arquivo mudar, exatamente para
impedir que dois ambientes divirjam em silêncio.

### 4.5 Estratégia de auditoria — dois níveis

O pedido diz "auditoria das operações". Isso são duas necessidades diferentes,
e confundi-las gera ou pouco demais ou muito demais.

**Nível 1 — carimbo em toda linha (quem criou, quem alterou, quando)**

`@MappedSuperclass EntidadeAuditavel` com `@CreatedDate`, `@CreatedBy`,
`@LastModifiedDate`, `@LastModifiedBy`, ativada por `@EnableJpaAuditing` +
um `AuditorAware` que lê o login do `SecurityContext`.

Isso é **recurso nativo do Spring Data JPA**. Custa uma classe base e uma
anotação de config. Não escrevemos listener, não escrevemos trigger.

**Nível 2 — trilha das operações que mexem em dinheiro**

Tabela `registro_auditoria`, append-only, escrita **explicitamente pelo service**
nas ações de `AcaoAuditoria`: login (sucesso e falha), baixa de pagamento,
transferência, emissão e cancelamento de fatura, alteração de papel.

Por que explícito e não um aspecto AOP que intercepta tudo: um interceptador
genérico grava ruído (todo GET, todo CRUD de categoria) e, pior, esconde a
decisão. Uma linha visível `auditoria.registrar(PAGAMENTO_REGISTRADO, ...)`
dentro do service mostra no código que aquela operação é crítica. Auditoria é
uma decisão de negócio, não um efeito colateral de infraestrutura.

**Por que não Hibernate Envers:** Envers versiona *todas* as mudanças de *todas*
as entidades auditadas, criando uma tabela `_AUD` espelho para cada uma —
dobrando o schema para responder "como estava esse registro em março?". Nossa
pergunta é outra: "quem registrou esse pagamento e quando?". Uma tabela responde.
`// ponytail: trilha própria. Envers se surgir requisito de reconstruir estado histórico.`

**Imutabilidade como auditoria:** `pagamento` e `movimento` são append-only por
design. A melhor trilha de auditoria é a que não precisa existir porque o dado
original nunca foi sobrescrito.

---

## 5. API REST

Base: `/api`. JSON. Todas as listagens são paginadas (`?page=0&size=20&sort=`),
respondendo o envelope `Page` do Spring Data.

Convenções: substantivo no plural, sem verbo na URL (o verbo é o método HTTP),
sub-recurso para relação de composição (`/titulos/{id}/pagamentos`).

### 5.1 Autenticação

| Método | URL | Objetivo | Auth |
|---|---|---|---|
| POST | `/api/auth/login` | Trocar credencial por JWT | público |

Request `{"login":"admin","senha":"..."}` →
Response `200 {"token":"eyJ...","tipo":"Bearer","expiraEm":"2026-08-22T19:00:00Z","papel":"ADMIN"}`
Erros: `400` corpo inválido · `401` credencial errada ou usuário inativo

> A resposta de erro é a **mesma** para login inexistente e senha errada. Dizer
> "usuário não encontrado" entrega ao atacante quais logins existem.

| GET | `/api/auth/me` | Dados do usuário do token | autenticado |
→ `200 {"login","nome","papel","permissoes":[...]}` · `401`

### 5.2 Parceiros (anel 1)

| Método | URL | Objetivo | Permissão | Sucesso | Erros |
|---|---|---|---|---|---|
| POST | `/api/parceiros` | Cadastrar | `PARCEIRO_ESCREVER` | `201` + `Location` | 400, 401, 403, 409 documento duplicado |
| GET | `/api/parceiros` | Listar (`?tipo=&nome=&ativo=`) | `LER` | `200` Page | 401, 403 |
| GET | `/api/parceiros/{id}` | Detalhe | `LER` | `200` | 401, 403, 404 |
| PUT | `/api/parceiros/{id}` | Atualizar | `PARCEIRO_ESCREVER` | `200` | 400, 401, 403, 404, 409 |
| PATCH | `/api/parceiros/{id}/ativo` | Ativar/desativar | `PARCEIRO_ESCREVER` | `204` | 401, 403, 404 |

Request POST: `{"nome","documento","tipo","email","telefone"}`
Response: `{"id","nome","documento","tipo","email","telefone","ativo","criadoEm"}`

**Sem `DELETE`.** Parceiro com título é referência histórica; apagar quebraria
o passado. A operação que o usuário realmente quer é desativar.

### 5.3 Títulos (anel 1 — o núcleo)

| Método | URL | Objetivo | Permissão | Sucesso | Erros |
|---|---|---|---|---|---|
| POST | `/api/titulos` | Lançar título | `TITULO_ESCREVER` | `201` | 400, 401, 403, 404 parceiro, 409 duplicado |
| GET | `/api/titulos` | Listar com filtros | `LER` | `200` Page | 400 filtro inválido, 401, 403 |
| GET | `/api/titulos/{id}` | Detalhe com saldo e encargos | `LER` | `200` | 401, 403, 404 |
| POST | `/api/titulos/{id}/pagamentos` | **Baixa** | `TITULO_BAIXAR` | `201` | 400, 401, 403, 404, **409** concorrência, **422** regra |
| GET | `/api/titulos/{id}/pagamentos` | Histórico | `LER` | `200` | 401, 403, 404 |

Filtros de `GET /api/titulos`: `tipo`, `status`, `parceiroId`, `categoriaId`,
`vencimentoDe`, `vencimentoAte`, `apenasVencidos`.

POST request:
```json
{ "tipo": "RECEBER", "parceiroId": 1, "categoriaId": 3,
  "numeroDocumento": "NF-1023", "valorOriginal": 10000.00,
  "emissao": "2026-08-01", "vencimento": "2026-09-01",
  "multaPercentual": 2.00, "jurosMensalPercentual": 1.00 }
```
GET `{id}` response:
```json
{ "id": 1, "tipo": "RECEBER", "parceiro": {"id":1,"nome":"ACME"},
  "valorOriginal": 10000.00, "totalPago": 7000.00, "saldo": 3000.00,
  "status": "PARCIALMENTE_PAGO", "vencimento": "2026-09-01",
  "vencido": true, "diasAtraso": 45,
  "encargos": {"multa":60.00,"juros":45.00,"totalDevido":3105.00} }
```

Baixa request: `{"valor": 3000.00, "dataPagamento": "2026-08-22", "observacao": "PIX", "contaId": 2}`
(`contaId` só a partir do anel 2)

> **Não existe** `PUT /titulos/{id}/saldo` nem `PATCH /titulos/{id}/status`.
> Por design. Saldo e status são consequência dos pagamentos; se a API deixasse
> escrevê-los, todas as invariantes da entidade viravam "esperamos que ninguém
> use esse endpoint". **Essa ausência é a decisão de API mais importante do
> sistema** — vale citar numa entrevista.

**409 vs 422:** 409 é conflito de *concorrência* (alguém escreveu antes de você;
tentar de novo pode funcionar). 422 é violação de *regra* (o request está bem
formado mas é impossível; tentar de novo dá o mesmo erro).

### 5.4 Categorias (anel 2)

| POST | `/api/categorias` | `CONTA_ESCREVER` | 201 · 400,409 |
| GET | `/api/categorias?tipo=` | `LER` | 200 |
| PUT | `/api/categorias/{id}` | `CONTA_ESCREVER` | 200 · 404,409 |
| PATCH | `/api/categorias/{id}/ativa` | `CONTA_ESCREVER` | 204 · 404 |

### 5.5 Contas e movimentos (anel 2)

| Método | URL | Objetivo | Permissão | Códigos |
|---|---|---|---|---|
| POST | `/api/contas` | Criar conta | `CONTA_ESCREVER` | 201 · 400,409 |
| GET | `/api/contas` | Listar com saldo | `LER` | 200 |
| GET | `/api/contas/{id}` | Detalhe | `LER` | 200 · 404 |
| GET | `/api/contas/{id}/extrato?de=&ate=` | Extrato paginado | `LER` | 200 · 400,404 |
| POST | `/api/contas/{id}/movimentos` | Lançar receita/despesa avulsa | `CONTA_ESCREVER` | 201 · 400,404,409,422 |
| POST | `/api/transferencias` | Transferir entre contas | `TRANSFERENCIA_EXECUTAR` | 201 · 400,404,409,422 |

Transferência request: `{"contaOrigemId":1,"contaDestinoId":2,"valor":500.00,"data":"2026-08-22","descricao":"..."}`
→ `201 {"transferenciaId":"uuid","origem":{...saldoApos},"destino":{...saldoApos}}`
`422` se origem == destino ou conta inativa.

### 5.6 Faturas (anel 3)

| POST | `/api/faturas` | Criar rascunho | `FATURA_EMITIR` | 201 |
| GET | `/api/faturas?status=&parceiroId=` | Listar | `LER` | 200 |
| GET | `/api/faturas/{id}` | Detalhe com itens e total | `LER` | 200 · 404 |
| PUT | `/api/faturas/{id}` | Editar (só RASCUNHO) | `FATURA_EMITIR` | 200 · 404, **422** se emitida |
| POST | `/api/faturas/{id}/emissao` | **Emitir → gera título** | `FATURA_EMITIR` | 201 · 404, 422 |
| POST | `/api/faturas/{id}/cancelamento` | Cancelar | `FATURA_EMITIR` | 204 · 404, 422 se já tem pagamento |

> Emitir e cancelar são `POST` em sub-recurso, não `PATCH status`. Elas são
> **transições de estado com efeito colateral** (criam um título), não edição
> de campo. A URL mostra isso.

### 5.7 Relatórios e dashboard

| Método | URL | Objetivo | Permissão | Anel |
|---|---|---|---|---|
| GET | `/api/relatorios/aging?tipo=&dataReferencia=` | Vencidos por faixa e parceiro | `LER` | 1 |
| GET | `/api/dashboard/resumo?de=&ate=` | Cartões do topo | `LER` | 3 |
| GET | `/api/dashboard/fluxo-caixa?de=&ate=&granularidade=MES` | Série temporal entrada/saída | `LER` | 3 |
| GET | `/api/relatorios/por-categoria?de=&ate=&tipo=` | Receita/despesa agrupada | `LER` | 3 |

`/dashboard/resumo` →
```json
{ "aReceber": 45000.00, "aPagar": 32000.00,
  "vencidoReceber": 8000.00, "vencidoPagar": 1200.00,
  "saldoTotalContas": 21500.00,
  "recebidoNoPeriodo": 15000.00, "pagoNoPeriodo": 9800.00 }
```

**Todos os relatórios são agregação em SQL/JPQL com projeção para DTO.** Nunca
`findAll()` seguido de laço em memória — isso funciona com 100 registros e cai
com 100 mil, e é exatamente o erro que um entrevistador procura.

### 5.8 Auditoria (anel 3)

| GET | `/api/auditoria?acao=&usuarioId=&de=&ate=` | `AUDITORIA_LER` (só ADMIN) | 200 · 403 |

Somente leitura. Não existe `POST`, `PUT` nem `DELETE` — trilha que se edita
não é trilha.

### 5.9 Operacionais

| GET | `/actuator/health` | público (liveness) |
| GET | `/actuator/info`, `/actuator/metrics` | `ADMIN` |
| GET | `/swagger-ui.html`, `/v3/api-docs` | público em dev, **desabilitado em prod** |

---

## 6. Segurança

### 6.1 Autenticação — JWT stateless

Fluxo: `POST /auth/login` → `AuthenticationManager` valida via
`UserDetailsService` + `BCryptPasswordEncoder` → `JwtService` assina o token →
cliente envia `Authorization: Bearer <token>` em toda requisição → `JwtAuthFilter`
valida e popula o `SecurityContext`.

Por que stateless: sem sessão em memória, o servidor não guarda estado de login.
Isso simplifica teste, deploy e escala horizontal. O preço é o da §6.4.

### 6.2 O token

- Algoritmo **HS256** (simétrico). Assimétrico (RS256) só compensa quando um
  serviço assina e outro valida sem compartilhar segredo — não é o caso.
- Claims: `sub` (login), `papel`, `permissoes`, `iat`, `exp`. **Nada sensível:**
  o payload é Base64, não criptografia — qualquer um lê. Token diz *quem é*,
  não guarda dado.
- Expiração **1 hora**.
- Segredo em `APP_JWT_SECRET` (env var), mínimo 32 caracteres (HS256 exige
  chave de 256 bits). **Nunca commitado.** `.env` no `.gitignore`,
  `.env.example` versionado sem valor real.
- Biblioteca: JJWT 0.13.0.

### 6.3 Papéis e permissões

O pedido cita "roles/permissões". A implementação:

```
Papel (o que a pessoa é)  →  Set<Permissao> (o que ela pode fazer)
```

| Papel | Permissões |
|---|---|
| `ADMIN` | todas |
| `FINANCEIRO` | `LER`, `PARCEIRO_ESCREVER`, `TITULO_ESCREVER`, `TITULO_BAIXAR`, `CONTA_ESCREVER`, `TRANSFERENCIA_EXECUTAR`, `FATURA_EMITIR` |
| `LEITURA` | `LER` |

O mapeamento é **estático, num enum** — não uma tabela de permissões no banco.

Por quê: tabela de permissões só se justifica quando um administrador precisa
recompor papéis em runtime, e isso exige tela de administração, cache de
autorização e invalidação. Com três papéis fixos, o enum entrega o mesmo
resultado com zero infraestrutura.

O que ganhamos ao ter permissões (em vez de checar papel direto): os controllers
usam `@PreAuthorize("hasAuthority('TITULO_BAIXAR')")`, não
`hasRole('FINANCEIRO')`. Criar um papel `TESOUREIRO` amanhã é adicionar uma
linha no enum — nenhum controller é tocado. **A autorização passa a falar sobre
a operação, não sobre cargos.**

`// ponytail: permissões em enum. Tabela quando alguém precisar criar papel sem deploy.`

O filtro publica as duas coisas como authorities: `ROLE_FINANCEIRO` e
`TITULO_BAIXAR`, então `hasRole` continua funcionando onde fizer sentido.

### 6.4 Refresh token — deliberadamente fora do v1

Refresh token não é "mais um endpoint": é armazenamento persistente, rotação,
detecção de reuso e revogação — um subsistema com sua própria superfície de
ataque. Sem front reclamando de sessão curta, ele resolve um problema que não
existe. Entra quando o Angular existir e a expiração de 1h realmente incomodar
(FASE 13+).

Consequência aceita: **um token emitido não pode ser revogado antes de expirar.**
Desativar um usuário só tem efeito no próximo login, em até 1 hora. Para este
sistema, aceitável — e saber enunciar a limitação vale mais do que fingir que
ela não existe.

### 6.5 Configuração do `SecurityFilterChain`

- `SessionCreationPolicy.STATELESS`
- CSRF **desabilitado** — CSRF explora cookie enviado automaticamente pelo
  navegador; um header `Authorization` preenchido por código não é enviado
  sozinho, então o vetor não existe. (Desabilitar CSRF com sessão por cookie
  seria falha grave. O que importa é o mecanismo, não a linha de config.)
- CORS restrito à origem do Angular, por perfil.
- Rotas públicas: `/api/auth/login`, `/actuator/health`, e em dev
  `/swagger-ui/**` + `/v3/api-docs/**`.
- `anyRequest().authenticated()` — **allowlist, nunca denylist**. Endpoint novo
  nasce protegido; esquecer de proteger é o erro que a arquitetura tem que
  tornar impossível.
- `@EnableMethodSecurity` para os `@PreAuthorize`.

### 6.6 Senhas

`BCryptPasswordEncoder` (força 10). BCrypt tem salt embutido e custo ajustável —
foi feito para ser lento, o que torna força bruta cara. SHA-256 é rápido, e
rapidez é exatamente o que um atacante quer.
Nunca logar senha, nem em `DEBUG`. `senhaHash` nunca aparece em response —
garantido por DTO próprio (o response é um `record` com os campos escolhidos,
não a entidade serializada; `@JsonIgnore` na entidade seria proteção que depende
de lembrar).

### 6.7 Validação de entrada

Bean Validation nos DTOs de request: `@NotNull`, `@NotBlank`, `@Positive`,
`@DecimalMin`, `@Size`, `@Email`, `@PastOrPresent`, `@Future`.
Regras compostas (documento válido, `vencimento >= emissao`) ficam no VO ou na
entidade — Bean Validation cobre forma, não regra de negócio.

Camadas de defesa, nesta ordem: `@Valid` (400) → invariante da entidade (422) →
constraint do banco (a rede de segurança). Redundância aqui é intencional.

**Injeção de SQL:** todo acesso é via JPA com parâmetro vinculado. Nenhuma query
por concatenação de string. Filtro dinâmico usa `Specification`, não SQL montado
à mão.

### 6.8 Outras proteções

| Vetor | Mitigação |
|---|---|
| Enumeração de usuários | Resposta de login idêntica para os dois casos |
| Força bruta no login | Auditar `LOGIN_FALHOU`. `// ponytail: sem rate limit no v1. Bucket4j se virar problema real.` |
| Vazamento em erro | `ApiError` sem stack trace nem SQL; detalhe só no log do servidor |
| Segredo no repositório | Env var + `.env` no `.gitignore` + `.env.example` sem valor |
| Dependência vulnerável | `dependency-check` no CI (FASE 15) |
| Mass assignment | DTO de entrada explícito por caso de uso; entidade nunca é bindada direto do request |

---

## 7. Tratamento de erros

### 7.1 Resposta padronizada

```java
record ApiError(
    Instant timestamp, int status, String erro, String mensagem,
    String path, String correlationId, List<CampoInvalido> campos) {}

record CampoInvalido(String campo, String mensagem) {}
```

Um formato só, para todo erro. Um cliente que sabe ler um erro sabe ler todos.
O `correlationId` é o mesmo do log: o usuário reporta o id, você acha a
requisição exata.

### 7.2 Hierarquia de exceções

```
RuntimeException
├── RecursoNaoEncontradoException      → 404
├── RegraDeNegocioException            → 422
│   ├── SaldoInsuficienteException
│   ├── TituloQuitadoException
│   └── FaturaJaEmitidaException
└── ConflitoDeDadosException           → 409
```

Todas **unchecked**. Checked exception obrigaria `throws` ou `try/catch` em cada
camada intermediária que não tem o que fazer com o erro — poluição sem ganho.
Quem trata é o handler global, num lugar só.

Subclasses de `RegraDeNegocioException` existem para o *teste* poder afirmar
qual regra quebrou (`assertThrows(SaldoInsuficienteException.class, ...)`), não
só que "deu 422".

### 7.3 Mapa completo

| Exceção | HTTP | Quando |
|---|---|---|
| `MethodArgumentNotValidException` | **400** | `@Valid` falhou — `campos` preenchido |
| `HttpMessageNotReadableException` | **400** | JSON malformado, enum inexistente |
| `MethodArgumentTypeMismatchException` | **400** | `?id=abc` |
| `BadCredentialsException` / token inválido | **401** | |
| `AccessDeniedException` | **403** | papel sem a permissão |
| `RecursoNaoEncontradoException` | **404** | |
| `NoHandlerFoundException` | **404** | rota inexistente |
| `HttpRequestMethodNotSupportedException` | **405** | |
| `DataIntegrityViolationException` | **409** | UNIQUE/FK violada |
| `ConflitoDeDadosException` | **409** | |
| `OptimisticLockingFailureException` | **409** | duas baixas simultâneas |
| `RegraDeNegocioException` | **422** | invariante de domínio |
| `Exception` | **500** | log completo com stack; cliente recebe mensagem genérica |

### 7.4 Regras do handler

1. **500 nunca vaza detalhe.** Stack trace, SQL e nome de classe vão para o log;
   o cliente recebe "Erro interno. Referência: {correlationId}". Detalhe técnico
   em resposta é reconhecimento gratuito para um atacante.
2. **Nada de 200 com erro no corpo.** O status HTTP é a resposta; `{"sucesso":false}`
   com 200 quebra todo cliente, cache e monitoramento.
3. **Log proporcional:** 4xx é `WARN` (culpa do cliente), 5xx é `ERROR` com
   stack (culpa nossa). Logar 404 como erro enche o log de ruído e esconde o
   incidente real.
4. **Mensagem para humano em português**, `erro` como código estável em
   maiúsculas (`SALDO_INSUFICIENTE`) — o cliente ramifica pelo código, não pelo
   texto, que pode mudar.

---

## 8. Estratégia de testes

### 8.1 Princípio

**Teste onde mora o risco, não onde é fácil escrever.** Cobertura alta em getters
não protege nada. O risco aqui é: cálculo de dinheiro, invariantes de saldo,
concorrência, autorização e as queries de agregação.

Meta prática: ~85% no pacote `domain`, ~70% nos services, sem meta em DTO e
config. Cobertura é diagnóstico, não objetivo — perseguir o número produz teste
que executa código sem afirmar nada.

### 8.2 Pirâmide

```
        ╱ Segurança ╲          poucos, @SpringBootTest + MockMvc
      ╱  Integração  ╲         alguns, Testcontainers
    ╱   Repositório   ╲        as queries que não são triviais
  ╱      Serviço       ╲       Mockito
╱        Domínio        ╲      MUITOS, JUnit puro, milissegundos
```

### 8.3 Camada por camada

**Domínio — JUnit 5 puro, sem Spring.** É onde vai a maior parte dos testes.
`Titulo`: pagamento acima do saldo (lança), valor zero e negativo (lança),
pagamento exato zera o saldo e vira `QUITADO`, quitado recusa novo pagamento,
sequência de parciais soma certo, saldo nunca fica negativo.
`CalculadoraEncargos` com `@ParameterizedTest`: vencimento hoje (zero), 1 dia,
30, 45, 90, saldo zero, arredondamento de dízima, valores altos.
Rodam em milissegundos e cobrem o risco central. **Se só existisse uma suíte,
seria esta.**

**Serviço — Mockito.** Orquestração, não aritmética: repositório vazio → lança
`RecursoNaoEncontradoException`; sucesso → `save` chamado uma vez; auditoria
registrada na baixa; regra de domínio propagada sem ser engolida.
Não re-testar aqui o cálculo já coberto no domínio — teste duplicado dobra o
custo de manutenção e não dobra a confiança.

**Repositório — `@DataJpaTest` + Testcontainers (Postgres real).** Só o que não
é trivial: a query do aging (bordas 30/31/60/61/90/91), filtros com
`Specification`, agregações do dashboard, `JOIN FETCH` sem N+1.
Não testar `findById` — isso testa o Spring Data, não o nosso código.

**Controller — `@WebMvcTest` com service mockado.** Status correto por cenário,
serialização do JSON, `@Valid` devolvendo 400 com a lista de campos, o handler
global mapeando as exceções.

**Segurança — `@SpringBootTest` + MockMvc.** Sem token → 401. Token expirado →
401. Token adulterado → 401. `LEITURA` em `POST /titulos` → 403. `FINANCEIRO`
em `POST /titulos` → 201. `FINANCEIRO` em `/api/auditoria` → 403.
**Estes testes não são opcionais.** Uma regra de autorização sem teste é uma
regra que ninguém sabe se está ligada.

**Integração — `@SpringBootTest` + Testcontainers.** Poucos, de ponta a ponta:
login → cria parceiro → cria título → duas baixas parciais → consulta saldo →
aging reflete. Concorrência: duas baixas simultâneas de R$ 6.000 num título de
R$ 10.000 → **uma 201 e uma 409**, saldo final correto, nunca negativo.
Reconciliação de caixa (anel 2): após N movimentos, `saldoAtual == saldoInicial + soma(movimentos)`.

**Sem H2.** O dialeto diverge do Postgres justamente em agregação e funções de
data — o que o aging e o dashboard usam. Teste verde no H2 e vermelho em
produção é pior que teste nenhum: dá confiança falsa. Docker já é pré-requisito
do projeto, então Testcontainers não adiciona dependência de ambiente.

**Frontend:** testes de service com `HttpTestingController` e do guard/interceptor.
Sem E2E no v1. `// ponytail: sem Cypress/Playwright. Adicionar se houver regressão de fluxo.`

### 8.4 Como escrever

TDD onde a regra é a entrega (domínio, cálculo, invariantes): teste vermelho
primeiro. É o que garante que o teste realmente falha quando deveria.
Nomes descrevendo comportamento: `naoAceitaPagamentoMaiorQueSaldo()`, não `test1()`.
Padrão **Given/When/Then** no corpo. Um `assert` conceitual por teste.

---

## 9. Observabilidade

Só o que responde a uma pergunta que a gente realmente vai fazer às 3 da manhã.

### 9.1 Logging

SLF4J + Logback (já vêm no Boot). Níveis: `ERROR` (quebrou, precisa de gente),
`WARN` (regra violada, esperado), `INFO` (eventos de negócio — pagamento,
transferência, login), `DEBUG` (só em dev).

**Correlation id:** um `OncePerRequestFilter` gera (ou lê do header
`X-Correlation-Id`) um id e coloca no **MDC**. O padrão do Logback inclui
`%X{correlationId}`, então toda linha daquela requisição carrega o mesmo id —
e o mesmo id vai no `ApiError`. O usuário reporta o código, você faz `grep`.
Isso resolve o problema real de log: achar as linhas certas.

Nunca logar: senha, token, hash, documento completo.
Perfil `docker`/`prod`: JSON de uma linha por evento (logstash-logback-encoder),
para o log ser consultável em vez de lido.

### 9.2 Health checks

Spring Boot Actuator, nativo. `/actuator/health` já agrega DB (`DataSource`) e
disco sem escrever nada. Expor `liveness` e `readiness` para o healthcheck do
Docker Compose e, um dia, do orquestrador.
Detalhe (`show-details`) só para `ADMIN` — health verboso público entrega
tecnologia e versão.

### 9.3 Métricas

Micrometer, já embutido no Actuator. De graça: latência e contagem por endpoint
(`http.server.requests`), pool de conexões HikariCP, memória, GC.

Duas métricas de negócio, custom, porque nenhuma métrica técnica responde a elas:
- `financeflow.pagamentos.registrados` (contador, tag `tipo`)
- `financeflow.lock.conflito` (contador) — conflito otimista subindo indica
  contenção real, não bug isolado

`// ponytail: sem Prometheus/Grafana. /actuator/metrics resolve até alguém precisar de série temporal.`

### 9.4 Identificação de erros

Sem Sentry no v1: `ERROR` com stack no log + correlation id cobre um sistema com
um dev e um servidor. Sentry entra quando houver usuário real reportando o que
ninguém consegue reproduzir.

### 9.5 Auditoria

Ver §4.5. É observabilidade de negócio ("quem baixou esse título?"), não de
infraestrutura, e por isso vive no banco e não no log: log rotaciona, trilha não.

---

## 10. Docker

### 10.1 Dockerfile — multi-stage

```
Stage 1 (build):   maven:3.9-eclipse-temurin-21  →  ./mvnw -B package
Stage 2 (runtime): eclipse-temurin:21-jre-alpine →  só o .jar
```

Multi-stage porque a imagem final não precisa de Maven, JDK nem código-fonte —
600 MB viram ~200 MB, e menos coisa instalada é menos superfície de ataque.

Detalhes: usuário não-root (`USER app`), cache de dependências em camada
separada (copiar `pom.xml` e baixar deps **antes** de copiar `src/`, para que
mudar código não reinvalide o download), `HEALTHCHECK` em `/actuator/health`,
`EXPOSE 8080`.

### 10.2 Docker Compose

```
services:
  db:   postgres:16-alpine
        volume nomeado (dado sobrevive a `down`)
        healthcheck: pg_isready
        porta 5432 exposta só em dev
  app:  build: .
        depends_on: db (condition: service_healthy)
        SPRING_PROFILES_ACTIVE=docker
        porta 8080
```

`depends_on` sozinho espera o container **subir**, não o Postgres **aceitar
conexão**. Sem `condition: service_healthy`, a app sobe primeiro, falha ao
conectar e reinicia — o clássico "funciona na segunda tentativa".

### 10.3 Variáveis de ambiente

Nenhum segredo em `application.yml`. `.env.example` versionado (sem valores),
`.env` no `.gitignore`.

```
POSTGRES_DB / POSTGRES_USER / POSTGRES_PASSWORD
SPRING_DATASOURCE_URL / USERNAME / PASSWORD
APP_JWT_SECRET          # >= 32 caracteres
APP_JWT_EXPIRACAO_MINUTOS=60
APP_FINANCEIRO_MULTA_PADRAO / JUROS_MENSAL_PADRAO
APP_CORS_ORIGENS
```

### 10.4 Ambiente local: Colima (nao Docker Desktop)

Esta maquina roda o Docker via **Colima**, e isso muda tres coisas. Ficam
registradas porque cada uma custou uma sessao de depuracao:

| Ponto | O que acontece | Como esta resolvido |
|---|---|---|
| **Porta do Postgres** | 5432 e 5433 ja estao ocupadas por outros projetos (`crm-veloster`, `legalrag`) | O compose publica em **5434**; `application.yml` aponta para la |
| **Versao do cliente Docker** | O Testcontainers 1.21.3 (fixado pelo Boot 3.5.6) negocia a API Docker 1.32; o Docker Engine 29 exige no minimo 1.40 e responde 400 | `<testcontainers.version>1.21.4</testcontainers.version>` no `pom.xml` |
| **Socket do Docker** | O Testcontainers procura `/var/run/docker.sock`, que nao existe no macOS com Colima. E o Ryuk monta o socket dentro de si mesmo pelo caminho do host, que nao existe dentro da VM | `docker.host` em `~/.testcontainers.properties` (por maquina) + `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock` no surefire (no repo, valido em qualquer ambiente) |

Alem disso: **o encaminhador de portas do Colima nao pega containers novos se
ficar muito tempo no ar.** Sintoma: `docker ps` mostra a porta publicada, mas
`nc -z localhost <porta>` falha, e o Testcontainers morre com
`Connection refused` numa porta dinamica. Diagnostico rapido:

```bash
lsof -nP -iTCP -sTCP:LISTEN | grep ssh   # as portas que o Colima realmente encaminha
```

Se a porta esperada nao estiver na lista: `colima restart`.

`~/.testcontainers.properties` e config de maquina e nao vai para o repositorio.
Quem clonar o projeto em Linux ou Docker Desktop nao precisa dele.

### 10.4 Perfis

| Perfil | Banco | Uso |
|---|---|---|
| `default` (dev) | Postgres do compose, `localhost:5432` | `./mvnw spring-boot:run`, Swagger ligado, log `DEBUG` |
| `test` | Testcontainers (efêmero) | `./mvnw test` |
| `docker` | serviço `db` do compose | app containerizada, log JSON |
| `prod` | env vars puras | Swagger **desligado**, log `INFO`, health sem detalhe |

Em todos: `ddl-auto=validate`, Flyway aplica. Nunca `update`.

Subir do zero:
```bash
cp .env.example .env    # preencher APP_JWT_SECRET
docker compose up -d
```

---

## 11. CI/CD — GitHub Actions

Um workflow, `.github/workflows/ci.yml`, em `push` e `pull_request` para `main`.

```
┌──────────────────────────────────────────────────┐
│ job: build-and-test        (ubuntu-latest)       │
│  1. checkout                                      │
│  2. setup-java 21 (temurin) + cache Maven        │
│  3. ./mvnw -B clean verify   ← compila + testa   │
│  4. upload do relatório de testes (always)       │
└──────────────────────────────────────────────────┘
                      ↓ (needs, só se verde)
┌──────────────────────────────────────────────────┐
│ job: docker-build                                 │
│  5. docker build (sem push)                       │
└──────────────────────────────────────────────────┘
```

Notas:
- **Testcontainers funciona no `ubuntu-latest`** — o runner tem Docker. É por
  isso que a escolha de Testcontainers em vez de H2 não cobra pedágio no CI.
- `cache: maven` no `setup-java` corta minutos de download.
- `clean verify` já roda `package`; não existe passo separado.
- **Sem deploy.** Deploy sem ambiente de destino é YAML que ninguém executa.
  Entra quando houver onde publicar.
- Frontend (FASE 13+): job paralelo com `npm ci && npm run build && npm test -- --watch=false`.
- Depois, se incomodar: `dependency-check` e badge de cobertura.
  `// ponytail: pipeline mínimo. Lint/SonarQube quando doer, não antes.`

---

## 12. Frontend — Angular

### 12.1 Fundamentos

Angular moderno: **standalone components** (sem `NgModule`), **signals** para
estado local, `inject()` em vez de constructor injection, rotas lazy por feature.

### 12.2 Estrutura

```
src/app/
├── core/                    singletons, carregado uma vez
│   ├── auth/       auth.service.ts, auth.guard.ts, role.guard.ts, token.storage.ts
│   ├── http/       auth.interceptor.ts, error.interceptor.ts, loading.interceptor.ts
│   └── models/     tipos TypeScript espelhando os DTOs da API
├── shared/                  reutilizável e burro
│   ├── components/ tabela-paginada, campo-moeda, badge-status, confirmar-dialog
│   ├── pipes/      moeda-brl.pipe, dias-atraso.pipe
│   └── directives/ tem-permissao.directive   ← esconde botão sem permissão
├── features/                uma pasta por módulo do backend, lazy
│   ├── auth/       login.page
│   ├── dashboard/  dashboard.page + cards + gráficos
│   ├── parceiros/  lista.page, formulario.page, parceiros.service
│   ├── titulos/    lista.page, detalhe.page, formulario.page, baixa.dialog
│   ├── contas/     lista.page, extrato.page, transferencia.dialog
│   ├── faturas/    lista.page, editor.page
│   └── relatorios/ aging.page, fluxo-caixa.page
├── layout/         shell (toolbar + sidenav + router-outlet)
└── app.routes.ts
```

Espelhar as features do backend não é coincidência: quando a API muda, um lugar
muda dos dois lados.

### 12.3 Páginas

| Rota | Página | Guard |
|---|---|---|
| `/login` | Login | público |
| `/` | Dashboard | `authGuard` |
| `/parceiros` · `/parceiros/:id` | Lista · Formulário | `authGuard` (+ `roleGuard` para editar) |
| `/titulos` · `/titulos/novo` · `/titulos/:id` | Lista com filtros · Formulário · Detalhe com baixa | `authGuard` |
| `/contas` · `/contas/:id/extrato` | Contas · Extrato | `authGuard` |
| `/faturas` · `/faturas/:id` | Lista · Editor | `authGuard` |
| `/relatorios/aging` · `/relatorios/fluxo-caixa` | Relatórios | `authGuard` |

### 12.4 Services

Um service por feature, `providedIn: 'root'`, retornando `Observable<T>` do
`HttpClient`. Só chamada HTTP e mapeamento — nenhuma regra de negócio.

**Regra dura: o frontend não recalcula nada de dinheiro.** Saldo, encargos,
totais e status vêm prontos da API. Duplicar o cálculo em TypeScript cria duas
verdades que divergem no primeiro ajuste — e a errada é sempre a que o usuário vê.
O front formata; o backend calcula.

### 12.5 Guards

- `authGuard` (`CanActivateFn`) — sem token válido → redireciona para `/login`
  guardando a URL pretendida
- `roleGuard` — checa permissão do token para rotas restritas

Segurança de verdade é no backend. O guard melhora a experiência (não mostra
tela que vai dar 403); ele não protege dado — qualquer um edita o JS do navegador.
Vale dizer isso numa entrevista.

### 12.6 Interceptors

| Interceptor | Faz |
|---|---|
| `authInterceptor` | Adiciona `Authorization: Bearer` em toda chamada para a API |
| `errorInterceptor` | 401 → logout + redirect · 403 → snackbar "sem permissão" · 422 → snackbar com a mensagem do `ApiError` · 400 → devolve `campos` para o formulário marcar os erros · 5xx → snackbar genérico com o `correlationId` |
| `loadingInterceptor` | Contador de requisições em voo → barra de progresso global |

Centralizar tratamento de erro aqui é o que evita `catchError` copiado em cada
componente.

### 12.7 Gerenciamento de estado

**Sem NgRx.** NgRx resolve estado compartilhado e complexo entre muitas telas
distantes, ao custo de actions, reducers, effects e selectors — 4 arquivos para
o que aqui é uma chamada HTTP. Este app é majoritariamente CRUD sobre servidor:
cada tela busca o que precisa e descarta.

O que usamos:
- **Estado de sessão** (usuário, papel, permissões): `signal` no `AuthService`,
  o único estado global de verdade
- **Estado de tela**: `signal` no próprio componente
- **Dados do servidor**: `Observable` direto no template com `async` pipe —
  sem cópia manual em variável, sem `unsubscribe` esquecido

`// ponytail: sem store. NgRx (ou TanStack Query) se o estado compartilhado entre telas virar dor real.`

### 12.8 Comunicação com a API

`HttpClient` + `environment.apiUrl` (`/api` em dev via proxy, absoluto em build).
Tipos TypeScript em `core/models` espelhando os `record`s do backend.
Paginação server-side: `MatPaginator` → `?page=&size=&sort=` → `Page<T>`.
Filtros com `debounceTime(300)` + `distinctUntilChanged()` + `switchMap` — o
`switchMap` cancela a requisição anterior, evitando que uma resposta antiga
chegue depois e sobrescreva a nova (bug clássico de busca).

Angular Material como design system: `MatTable`, `MatPaginator`, `MatDialog`,
`MatSnackBar`, `MatDatepicker`. Nenhuma biblioteca de gráfico até o dashboard
existir; então, uma só.

Acessibilidade não é opcional: label em todo campo, foco visível, navegação por
teclado nos diálogos, contraste mínimo. Material entrega a maior parte se os
componentes forem usados como previsto.

---

## 13. Roadmap de implementação

Cada fase é entregável, testável e commitável sozinha. Regra: **nenhuma fase
começa antes de a anterior ter os testes verdes.**

As FASES 01–10 correspondem às Tasks 1–10 de
`docs/superpowers/plans/2026-08-22-ap-ar-v1.md`, onde estão detalhadas passo a
passo. Aqui está o mapa; lá está o roteiro.

---

### ANEL 1 — Núcleo AP/AR (já planejado em detalhe)

#### FASE 01 — Fundação do build e infraestrutura
**Objetivo:** projeto que compila em Java 21 / Boot 3.5.x, sobe contra Postgres
em Docker e roda `./mvnw clean verify` verde.
**Arquivos:** `pom.xml` (corrigir Boot 4.1.1→3.5.x e Java 17→21), `application.yml`
(perfis), `docker-compose.yml`, `.env.example`, `.gitignore`.
**Conhecimentos:** Maven (parent POM, starters, versões), perfis do Spring,
Docker Compose, variáveis de ambiente.
**Concluída quando:** `./mvnw clean verify` passa · `docker compose up -d` sobe
o Postgres saudável · app conecta no banco · nenhum segredo no repositório.

#### FASE 02 — `Parceiro`: primeira entidade e o ciclo Flyway/JPA
**Objetivo:** aprender o ciclo completo (migration → entidade → repositório →
teste com Testcontainers) na entidade mais simples.
**Arquivos:** `V1__parceiro.sql`, `Parceiro.java`, `TipoParceiro`, `Documento` (VO),
`ParceiroRepository`, `ParceiroRepositoryTest`.
**Conhecimentos:** Flyway, `@Entity`/`@Id`/`@Column`, `ddl-auto=validate`,
`@Enumerated(STRING)`, Spring Data, Testcontainers, `record` como VO.
**Concluída quando:** migration aplica · Hibernate valida o mapeamento · salvar
e buscar funciona contra Postgres real · documento duplicado viola a constraint.

#### FASE 03 — `Titulo` e `Pagamento`: as invariantes
**Objetivo:** o coração do sistema. Entidade que protege o próprio estado.
**Arquivos:** `V2__titulo_pagamento.sql`, `Titulo.java`, `Pagamento.java`,
`StatusTitulo`, `TipoTitulo`, `TituloTest` (**TDD, muitos casos**).
**Conhecimentos:** encapsulamento aplicado a invariante, `BigDecimal` e escala,
`@OneToMany` com `cascade` + `orphanRemoval`, `@Version`, agregado, POO de verdade.
**Concluída quando:** não existe `setSaldo` nem `setStatus` · pagamento acima do
saldo lança · valor ≤ 0 lança · quitado recusa novo pagamento · transições de
status corretas · testes rodam **sem Spring**.
> **Esta é a fase mais importante do projeto.** É a que você vai explicar na
> entrevista. Não apresse.

#### FASE 04 — Cálculo de encargos
**Objetivo:** multa e juros pro rata, corretos até o centavo, calculados na
consulta e nunca persistidos.
**Arquivos:** `CalculadoraEncargos`, `EncargosCalculados` (VO), `CalculadoraEncargosTest`
(`@ParameterizedTest`).
**Conhecimentos:** `BigDecimal.divide` com escala e `RoundingMode`, `ChronoUnit.DAYS`,
teste parametrizado, por que `double` é proibido.
**Concluída quando:** 45 dias com 2% + 1%/mês bate o valor esperado a 2 casas ·
saldo zero e vencimento futuro dão zero · dízima não lança · nenhum `double`.

#### FASE 05 — Tratamento de erros padronizado
**Objetivo:** todo erro sai no mesmo formato, com o status certo.
**Arquivos:** `ApiError`, `CampoInvalido`, `GlobalExceptionHandler`,
`RecursoNaoEncontradoException`, `RegraDeNegocioException`, `CorrelationIdFilter`.
**Conhecimentos:** `@RestControllerAdvice`, `@ExceptionHandler`, `ResponseEntity`,
semântica dos status HTTP, MDC do SLF4J.
**Concluída quando:** cada exceção do mapa (§7.3) devolve o status certo ·
nenhum 500 vaza stack · `correlationId` aparece no log e na resposta.

#### FASE 06 — Autenticação JWT e autorização
**Objetivo:** login funcional, endpoints protegidos por permissão.
**Arquivos:** `V3__usuario.sql`, `V4__seed_usuarios.sql`, `Usuario`, `Papel`,
`Permissao`, `JwtService`, `JwtAuthFilter`, `SecurityConfig`, `AuthController`,
`SegurancaIntegrationTest`.
**Conhecimentos:** filter chain do Spring Security, `OncePerRequestFilter`,
`SecurityContextHolder`, estrutura do JWT, BCrypt, `@PreAuthorize`, stateless.
**Concluída quando:** login devolve token válido · sem token → 401 · token
adulterado → 401 · `LEITURA` em `POST` → 403 · segredo vem de env var.

#### FASE 07 — CRUD de parceiros
**Objetivo:** primeira feature de ponta a ponta (HTTP → serviço → banco).
**Arquivos:** `ParceiroController/Service`, DTOs (`record`), testes de controller
e service.
**Conhecimentos:** `@RestController`, `@Valid`, DTO vs entidade, `Pageable`,
`@Transactional`, `@WebMvcTest`, Mockito.
**Concluída quando:** os 5 endpoints respondem os códigos da §5.2 · a entidade
nunca é serializada direto · listagem pagina · documento duplicado → 409.

#### FASE 08 — Títulos e baixa de pagamento
**Objetivo:** a operação crítica exposta pela API, com concorrência tratada.
**Arquivos:** `TituloController/Service/Repository`, DTOs, `TituloConcorrenciaTest`.
**Conhecimentos:** `Specification` para filtro dinâmico, fronteira transacional,
lock otimista → 409, projeção para DTO, evitar N+1.
**Concluída quando:** baixa acima do saldo → 422 **e não grava nada** · duas
baixas simultâneas → uma 201 e uma 409 · saldo nunca negativo · não existe
endpoint que escreva saldo ou status · GET detalhe traz saldo e encargos.

#### FASE 09 — Relatório de aging
**Objetivo:** agregação em SQL, não em memória.
**Arquivos:** `AgingController/Service/Repository`, `FaixaAging`, DTOs de
projeção, `AgingRepositoryTest` (Testcontainers).
**Conhecimentos:** JPQL com `GROUP BY` e `CASE`, projeção por construtor,
índice parcial, teste de borda.
**Concluída quando:** bordas 30/31/60/61/90/91 classificam certo · sem
`findAll()` + laço · só títulos com saldo > 0 · totais batem com a soma manual.

#### FASE 10 — Swagger, README e fechamento do v1
**Objetivo:** o projeto ser compreensível por outra pessoa em 5 minutos.
**Arquivos:** `OpenApiConfig`, anotações nos controllers, `README.md`.
**Conhecimentos:** springdoc-openapi, autenticação Bearer no Swagger UI,
escrita de README.
**Concluída quando:** todos os endpoints documentados com exemplo · dá para
logar e chamar a API pelo Swagger · README explica subir do zero e as decisões
de design · os 10 critérios de aceite do spec AP/AR passam.

> **Marco: o v1 está pronto e é apresentável.** Se o tempo acabar aqui, você
> tem um projeto de portfólio completo e defensável. Tudo abaixo é ampliação.

---

### ANEL 2 — Caixa

#### FASE 11 — Categorias
**Objetivo:** classificação de receita/despesa, pré-requisito dos relatórios.
**Arquivos:** `V5__categoria.sql`, `Categoria`, `TipoCategoria`, controller,
service, repository, DTOs.
**Conhecimentos:** repetição consciente do padrão da FASE 07 — a segunda vez
deve ser rápida; se não for, o padrão não está claro ainda.
**Concluída quando:** CRUD com soft delete · título aceita `categoriaId` opcional
· nome duplicado por tipo → 409.

#### FASE 12 — Contas, movimentos e transferências
**Objetivo:** o regime de caixa, com saldo materializado e consistente.
**Arquivos:** `V6__conta_movimento.sql`, `ContaFinanceira`, `Movimento`,
`TipoConta`, `TipoMovimento`, `ContaController/Service/Repository`,
`TransferenciaService`, `ReconciliacaoSaldoTest`.
**Conhecimentos:** saldo materializado vs. calculado (e por que a escolha difere
da do `Titulo`), transação cobrindo dois agregados, append-only, `@Version` em
concorrência de saldo, extrato paginado.
**Concluída quando:** transferência gera exatamente 2 movimentos com soma zero,
mesma transação · falha em qualquer ponto não deixa movimento órfão · origem ==
destino → 422 · `saldoAtual == saldoInicial + soma(movimentos)` sempre ·
transferências simultâneas não corrompem saldo · pagamento com `contaId` gera
movimento.

---

### ANEL 3 — Comercial, visão e frontend

#### FASE 13 — Faturas
**Objetivo:** documento comercial que gera obrigação financeira.
**Arquivos:** `V7__fatura.sql`, `Fatura`, `ItemFatura`, `StatusFatura`,
`FaturaController/Service/Repository`.
**Conhecimentos:** agregado com coleção de itens, total calculado, transição de
estado com efeito colateral, comunicação entre módulos **via service** (nunca
via repositório do outro módulo).
**Concluída quando:** total é sempre a soma dos itens · `EMITIDA` não é editável
(422) · emitir cria o título na mesma transação · cancelar com pagamento → 422.

#### FASE 14 — Dashboard, relatórios e auditoria
**Objetivo:** as consultas de visão gerencial e a trilha das operações críticas.
**Arquivos:** `V8__registro_auditoria.sql`, `RegistroAuditoria`, `AcaoAuditoria`,
`AuditoriaService`, `DashboardController/Service`, `EntidadeAuditavel`,
`AuditorAwareImpl`.
**Conhecimentos:** JPA Auditing nativo, agregação temporal em SQL, projeção,
`@EnableJpaAuditing`, decisão explícita vs. AOP.
**Concluída quando:** `/dashboard/resumo` responde em uma consulta por cartão ·
fluxo de caixa agrupa por mês em SQL · toda tabela carrega `criado_por` correto ·
baixa e transferência gravam trilha · trilha não tem endpoint de escrita ·
somente `ADMIN` lê auditoria.

#### FASE 15 — Docker da aplicação e CI
**Objetivo:** `docker compose up` sobe o sistema inteiro; o CI roda sozinho.
**Arquivos:** `Dockerfile` (multi-stage), `docker-compose.yml` (serviço `app`),
`.github/workflows/ci.yml`.
**Conhecimentos:** multi-stage build, camadas e cache, usuário não-root,
healthcheck, GitHub Actions, Testcontainers no runner.
**Concluída quando:** máquina limpa sobe tudo com um comando · imagem final
< 250 MB · app espera o banco ficar saudável · CI verde no push · nenhum segredo
no workflow.

#### FASE 16 — Angular: fundação e autenticação
**Objetivo:** o esqueleto do front, com login funcionando de ponta a ponta.
**Arquivos:** projeto Angular, `core/auth/*`, `core/http/*`, `layout/shell`,
`features/auth/login.page`, `app.routes.ts`.
**Conhecimentos:** Angular CLI, standalone components, `HttpClient`, interceptors
funcionais, `CanActivateFn`, signals, Angular Material, RxJS básico.
**Concluída quando:** login guarda o token e redireciona · rota protegida sem
token volta para `/login` · toda chamada leva o header · 401 desloga · o front
não conhece nenhuma regra de negócio.

#### FASE 17 — Angular: telas de negócio
**Objetivo:** CRUD de parceiros, títulos com filtros, baixa, extrato, dashboard.
**Arquivos:** `features/{parceiros,titulos,contas,faturas,relatorios,dashboard}/`,
componentes compartilhados, pipes.
**Conhecimentos:** reactive forms com validação, `MatTable` + paginação
server-side, `MatDialog`, `debounceTime`/`switchMap`, exibir erro 422 vindo da
API, `async` pipe.
**Concluída quando:** todo endpoint do backend tem tela · paginação e filtros são
server-side · nenhum valor de dinheiro é calculado no TypeScript · erro da API
aparece no campo certo do formulário · botão sem permissão não é renderizado.

#### FASE 18 — Polimento final
**Objetivo:** o projeto pronto para ser mostrado.
**Arquivos:** `README.md` com screenshots e diagrama, `docs/`, seed de dados de
demonstração.
**Concluída quando:** README abre com o que o sistema faz, como subir em 2
comandos e as 5 principais decisões de design · existe dado de exemplo para a
demo não parecer vazia · você consegue explicar qualquer arquivo do projeto.

---

## 14. Riscos

| # | Risco | Impacto | Mitigação |
|---|---|---|---|
| 1 | **Escopo:** perseguir as 12 features e não terminar nenhuma | Fatal para o portfólio | Anéis. O anel 1 é entregável sozinho. Não começar o 2 antes do 1 fechar |
| 2 | Arredondamento acumulado em juros pro rata | Centavos errados = sistema financeiro sem credibilidade | Escala e `RoundingMode` explícitos; `@ParameterizedTest` nas bordas; `double` proibido |
| 3 | Duas baixas simultâneas corrompendo saldo | Corrupção silenciosa de dado | `@Version` + tradução para 409 + teste de concorrência real |
| 4 | `saldoAtual` da conta divergindo dos movimentos | Saldo mentindo em toda tela | Atualização na mesma transação + `@Version` + teste de reconciliação |
| 5 | Segredo JWT vazando no repositório | Comprometimento total | Env var, `.env` no `.gitignore`, `.env.example` sem valor real |
| 6 | N+1 em listagens | Lento com volume, invisível em dev | `LAZY` por padrão + projeção/`JOIN FETCH` explícito + `spring.jpa.show-sql` em dev |
| 7 | Aging/dashboard lentos com volume | Timeout na tela mais vista | Agregação em SQL; índices parciais; **medir antes de denormalizar** |
| 8 | Frontend recalculando dinheiro | Duas verdades divergindo | Regra dura: API calcula, front formata |
| 9 | Módulos vazando um no outro | Modular monolith virando monolito comum | Dependência só via service + DTO; ArchUnit se furar |
| 10 | Sobre-engenharia por ansiedade de portfólio | Complexidade que o entrevistador vai pedir para justificar | `// ponytail:` marcando cada simplificação com o gatilho de upgrade. Saber *por que não* fez vale tanto quanto ter feito |
| 11 | Token não revogável por até 1h | Desativar usuário não tem efeito imediato | Limitação aceita e documentada; refresh token quando o front pedir |
| 12 | Aprender e construir ao mesmo tempo → parar no meio | Projeto abandonado | Fases pequenas, cada uma commitável. Um commit por fase é progresso visível |

---

## 15. Débito registrado

Tudo marcado com `// ponytail:` no código, com o gatilho que justifica pagar:

| Débito | Pagar quando |
|---|---|
| Encargos informativos, não amortizados | Houver requisito contábil de composição da baixa |
| Aging agrega em query, sem saldo denormalizado | Medir lentidão com volume real |
| Usuários criados por migration, sem CRUD | Mais de um time usar o sistema |
| Sem refresh token | Front reclamar de sessão de 1h |
| Categoria plana, sem hierarquia | Alguém pedir subcategoria |
| Permissões em enum, não em tabela | Precisar criar papel sem deploy |
| Sem rate limit no login | Força bruta virar problema real |
| Sem Prometheus/Grafana | Precisar de série temporal histórica |
| Sem NgRx no front | Estado compartilhado entre telas virar dor |
| Sem E2E no front | Houver regressão de fluxo |
| Modelo único (JPA = domínio) | JPA começar a distorcer o domínio |
| Fronteira de módulo por convenção | Alguém furar a regra |
| Sem VO `Dinheiro` | Aritmética vazar para fora do domínio |

---

## 16. Fora de escopo (documentado, não construído)

Partida dobrada e plano de contas · conciliação bancária e importação de extrato
(OFX/CNAB) · multiempresa (multi-tenant) · estorno e cancelamento de pagamento ·
títulos recorrentes e parcelamento automático · anexo de documentos · integração
bancária e boleto · notificação por e-mail · exportação PDF/Excel · i18n.

Cada um é justificável numa entrevista como decisão de escopo, não como
esquecimento. **Um sistema que sabe o que não faz é mais maduro que um que
tentou fazer tudo.**
