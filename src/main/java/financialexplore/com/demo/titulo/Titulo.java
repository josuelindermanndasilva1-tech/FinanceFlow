package financialexplore.com.demo.titulo;

import financialexplore.com.demo.parceiro.Parceiro;
import financialexplore.com.demo.shared.RegraDeNegocioException;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Titulo financeiro — serve tanto para contas a pagar quanto a receber.
 *
 * Regra central: saldo e status NAO sao escritos de fora. Sao consequencia
 * dos pagamentos registrados. Por isso nao existe setSaldo nem setStatus.
 */
@Entity
@Table(name = "titulo")
public class Titulo {

    private static final int ESCALA_MONETARIA = 2;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "parceiro_id", nullable = false)
    private Parceiro parceiro;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private TipoTitulo tipo;

    @Column(name = "numero_documento", nullable = false, length = 50)
    private String numeroDocumento;

    @Column(name = "valor_original", nullable = false, precision = 19, scale = 2)
    private BigDecimal valorOriginal;

    @Column(nullable = false)
    private LocalDate emissao;

    @Column(nullable = false)
    private LocalDate vencimento;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private StatusTitulo status = StatusTitulo.ABERTO;

    @Column(name = "multa_percentual", nullable = false, precision = 5, scale = 2)
    private BigDecimal multaPercentual;

    @Column(name = "juros_mensal_percentual", nullable = false, precision = 5, scale = 2)
    private BigDecimal jurosMensalPercentual;

    @OneToMany(mappedBy = "titulo", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<Pagamento> pagamentos = new ArrayList<>();

    /** Lock otimista: duas baixas simultaneas nao podem furar o saldo. */
    @Version
    private Long versao;

    /** Exigido pelo JPA. */
    protected Titulo() {
    }

    public Titulo(Parceiro parceiro, TipoTitulo tipo, String numeroDocumento,
                  BigDecimal valorOriginal, LocalDate emissao, LocalDate vencimento,
                  BigDecimal multaPercentual, BigDecimal jurosMensalPercentual) {
        if (parceiro == null) {
            throw new IllegalArgumentException("Parceiro e obrigatorio.");
        }
        if (tipo == null) {
            throw new IllegalArgumentException("Tipo do titulo e obrigatorio.");
        }
        if (numeroDocumento == null || numeroDocumento.isBlank()) {
            throw new IllegalArgumentException("Numero do documento e obrigatorio.");
        }
        if (valorOriginal == null || valorOriginal.signum() <= 0) {
            throw new IllegalArgumentException("Valor original deve ser maior que zero.");
        }
        if (emissao == null || vencimento == null) {
            throw new IllegalArgumentException("Emissao e vencimento sao obrigatorios.");
        }
        if (vencimento.isBefore(emissao)) {
            throw new IllegalArgumentException("Vencimento nao pode ser anterior a emissao.");
        }
        if (multaPercentual == null || multaPercentual.signum() < 0) {
            throw new IllegalArgumentException("Multa percentual nao pode ser negativa.");
        }
        if (jurosMensalPercentual == null || jurosMensalPercentual.signum() < 0) {
            throw new IllegalArgumentException("Juros mensal percentual nao pode ser negativo.");
        }
        this.parceiro = parceiro;
        this.tipo = tipo;
        this.numeroDocumento = numeroDocumento.trim();
        this.valorOriginal = valorOriginal.setScale(ESCALA_MONETARIA, RoundingMode.HALF_UP);
        this.emissao = emissao;
        this.vencimento = vencimento;
        this.multaPercentual = multaPercentual;
        this.jurosMensalPercentual = jurosMensalPercentual;
        this.status = StatusTitulo.ABERTO;
    }

    /**
     * Registra uma baixa. Recusa qualquer valor que violaria as invariantes,
     * e so entao recalcula o status.
     */
    public void registrarPagamento(BigDecimal valor, LocalDate data, String observacao) {
        if (valor == null || valor.signum() <= 0) {
            throw new RegraDeNegocioException("Valor do pagamento deve ser maior que zero.");
        }
        if (data == null) {
            throw new RegraDeNegocioException("Data do pagamento e obrigatoria.");
        }
        if (status == StatusTitulo.QUITADO) {
            throw new RegraDeNegocioException("Titulo ja esta quitado e nao aceita novos pagamentos.");
        }
        BigDecimal saldoAtual = saldo();
        if (valor.compareTo(saldoAtual) > 0) {
            throw new RegraDeNegocioException(
                    "Valor do pagamento (%s) excede o saldo do titulo (%s)."
                            .formatted(valor.toPlainString(), saldoAtual.toPlainString()));
        }
        pagamentos.add(new Pagamento(this, valor.setScale(ESCALA_MONETARIA, RoundingMode.HALF_UP),
                data, observacao));
        recalcularStatus();
    }

    public BigDecimal totalPago() {
        return pagamentos.stream()
                .map(Pagamento::getValor)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(ESCALA_MONETARIA, RoundingMode.HALF_UP);
    }

    public BigDecimal saldo() {
        return valorOriginal.subtract(totalPago())
                .setScale(ESCALA_MONETARIA, RoundingMode.HALF_UP);
    }

    /** Vencido depende da data da consulta — por isso nao e um status salvo. */
    public boolean vencidoEm(LocalDate referencia) {
        return referencia.isAfter(vencimento) && saldo().signum() > 0;
    }

    private void recalcularStatus() {
        BigDecimal pago = totalPago();
        if (pago.signum() == 0) {
            this.status = StatusTitulo.ABERTO;
        } else if (pago.compareTo(valorOriginal) >= 0) {
            this.status = StatusTitulo.QUITADO;
        } else {
            this.status = StatusTitulo.PARCIALMENTE_PAGO;
        }
    }

    public Long getId() {
        return id;
    }

    public Parceiro getParceiro() {
        return parceiro;
    }

    public TipoTitulo getTipo() {
        return tipo;
    }

    public String getNumeroDocumento() {
        return numeroDocumento;
    }

    public BigDecimal getValorOriginal() {
        return valorOriginal;
    }

    public LocalDate getEmissao() {
        return emissao;
    }

    public LocalDate getVencimento() {
        return vencimento;
    }

    public StatusTitulo getStatus() {
        return status;
    }

    public BigDecimal getMultaPercentual() {
        return multaPercentual;
    }

    public BigDecimal getJurosMensalPercentual() {
        return jurosMensalPercentual;
    }

    /** Imutavel: quem quiser incluir pagamento passa por registrarPagamento(). */
    public List<Pagamento> getPagamentos() {
        return Collections.unmodifiableList(pagamentos);
    }
}
