CREATE TABLE titulo (
    id                      BIGSERIAL PRIMARY KEY,
    parceiro_id             BIGINT        NOT NULL REFERENCES parceiro (id),
    tipo                    VARCHAR(10)   NOT NULL,
    numero_documento        VARCHAR(50)   NOT NULL,
    valor_original          NUMERIC(19,2) NOT NULL CHECK (valor_original > 0),
    emissao                 DATE          NOT NULL,
    vencimento              DATE          NOT NULL,
    status                  VARCHAR(20)   NOT NULL,
    multa_percentual        NUMERIC(5,2)  NOT NULL CHECK (multa_percentual >= 0),
    juros_mensal_percentual NUMERIC(5,2)  NOT NULL CHECK (juros_mensal_percentual >= 0),
    versao                  BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT ck_titulo_vencimento_apos_emissao CHECK (vencimento >= emissao)
);

CREATE INDEX idx_titulo_vencimento ON titulo (vencimento);
CREATE INDEX idx_titulo_parceiro   ON titulo (parceiro_id);
CREATE INDEX idx_titulo_tipo       ON titulo (tipo);

CREATE TABLE pagamento (
    id             BIGSERIAL PRIMARY KEY,
    titulo_id      BIGINT        NOT NULL REFERENCES titulo (id),
    valor          NUMERIC(19,2) NOT NULL CHECK (valor > 0),
    data_pagamento DATE          NOT NULL,
    observacao     VARCHAR(255)
);

CREATE INDEX idx_pagamento_titulo ON pagamento (titulo_id);
