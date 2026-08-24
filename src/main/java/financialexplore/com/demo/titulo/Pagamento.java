package financialexplore.com.demo.titulo;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "pagamento")
public class Pagamento {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "titulo_id", nullable = false)
    private Titulo titulo;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal valor;

    @Column(name = "data_pagamento", nullable = false)
    private LocalDate dataPagamento;

    @Column(length = 255)
    private String observacao;

    /** Exigido pelo JPA. */
    protected Pagamento() {
    }

    /**
     * Package-private de proposito: so o Titulo cria pagamento, atraves de
     * registrarPagamento(). Se qualquer classe pudesse instanciar Pagamento
     * direto, as invariantes do Titulo deixariam de valer.
     */
    Pagamento(Titulo titulo, BigDecimal valor, LocalDate dataPagamento, String observacao) {
        this.titulo = titulo;
        this.valor = valor;
        this.dataPagamento = dataPagamento;
        this.observacao = observacao;
    }

    public Long getId() {
        return id;
    }

    public BigDecimal getValor() {
        return valor;
    }

    public LocalDate getDataPagamento() {
        return dataPagamento;
    }

    public String getObservacao() {
        return observacao;
    }
}
