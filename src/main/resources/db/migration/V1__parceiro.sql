CREATE TABLE parceiro (
    id         BIGSERIAL PRIMARY KEY,
    nome       VARCHAR(150) NOT NULL,
    documento  VARCHAR(20)  NOT NULL UNIQUE,
    tipo       VARCHAR(20)  NOT NULL
);

CREATE INDEX idx_parceiro_tipo ON parceiro (tipo);