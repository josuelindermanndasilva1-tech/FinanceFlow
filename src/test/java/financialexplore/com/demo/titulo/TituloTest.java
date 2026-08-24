package financialexplore.com.demo.titulo;

import financialexplore.com.demo.parceiro.Parceiro;
import financialexplore.com.demo.parceiro.TipoParceiro;
import financialexplore.com.demo.shared.RegraDeNegocioException;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Teste do dominio puro: sem Spring, sem banco, sem mock.
 * Roda em milissegundos e cobre onde mora o risco de verdade.
 */
class TituloTest {

    private static final LocalDate EMISSAO = LocalDate.of(2026, 1, 10);
    private static final LocalDate VENCIMENTO = LocalDate.of(2026, 2, 10);

    private Titulo tituloDe(String valor) {
        var parceiro = new Parceiro("Fornecedor Alfa", "11222333000181", TipoParceiro.FORNECEDOR);
        return new Titulo(parceiro, TipoTitulo.PAGAR, "NF-1001",
                new BigDecimal(valor), EMISSAO, VENCIMENTO,
                new BigDecimal("2.00"), new BigDecimal("1.00"));
    }

    @Test
    void nasceAbertoComSaldoIgualAoValorOriginal() {
        var titulo = tituloDe("10000.00");

        assertThat(titulo.getStatus()).isEqualTo(StatusTitulo.ABERTO);
        assertThat(titulo.saldo()).isEqualByComparingTo("10000.00");
        assertThat(titulo.totalPago()).isEqualByComparingTo("0.00");
    }

    @Test
    void pagamentoParcialReduzSaldoEMudaStatus() {
        var titulo = tituloDe("10000.00");

        titulo.registrarPagamento(new BigDecimal("3000.00"), VENCIMENTO, null);

        assertThat(titulo.getStatus()).isEqualTo(StatusTitulo.PARCIALMENTE_PAGO);
        assertThat(titulo.saldo()).isEqualByComparingTo("7000.00");
    }

    @Test
    void doisPagamentosParciaisAcumulam() {
        var titulo = tituloDe("10000.00");

        titulo.registrarPagamento(new BigDecimal("3000.00"), VENCIMENTO, null);
        titulo.registrarPagamento(new BigDecimal("4000.00"), VENCIMENTO, null);

        assertThat(titulo.totalPago()).isEqualByComparingTo("7000.00");
        assertThat(titulo.saldo()).isEqualByComparingTo("3000.00");
        assertThat(titulo.getStatus()).isEqualTo(StatusTitulo.PARCIALMENTE_PAGO);
        assertThat(titulo.getPagamentos()).hasSize(2);
    }

    @Test
    void pagamentoDoSaldoRestanteQuitaOTitulo() {
        var titulo = tituloDe("10000.00");
        titulo.registrarPagamento(new BigDecimal("7000.00"), VENCIMENTO, null);

        titulo.registrarPagamento(new BigDecimal("3000.00"), VENCIMENTO, null);

        assertThat(titulo.getStatus()).isEqualTo(StatusTitulo.QUITADO);
        assertThat(titulo.saldo()).isEqualByComparingTo("0.00");
    }

    @Test
    void recusaPagamentoAcimaDoSaldo() {
        var titulo = tituloDe("10000.00");
        titulo.registrarPagamento(new BigDecimal("8000.00"), VENCIMENTO, null);

        assertThatThrownBy(() -> titulo.registrarPagamento(new BigDecimal("2000.01"), VENCIMENTO, null))
                .isInstanceOf(RegraDeNegocioException.class)
                .hasMessageContaining("excede o saldo");

        // E o mais importante: nada foi gravado.
        assertThat(titulo.saldo()).isEqualByComparingTo("2000.00");
        assertThat(titulo.getPagamentos()).hasSize(1);
    }

    @Test
    void recusaPagamentoZeradoOuNegativo() {
        var titulo = tituloDe("1000.00");

        assertThatThrownBy(() -> titulo.registrarPagamento(BigDecimal.ZERO, VENCIMENTO, null))
                .isInstanceOf(RegraDeNegocioException.class);
        assertThatThrownBy(() -> titulo.registrarPagamento(new BigDecimal("-50.00"), VENCIMENTO, null))
                .isInstanceOf(RegraDeNegocioException.class);

        assertThat(titulo.getPagamentos()).isEmpty();
    }

    @Test
    void tituloQuitadoNaoAceitaNovoPagamento() {
        var titulo = tituloDe("500.00");
        titulo.registrarPagamento(new BigDecimal("500.00"), VENCIMENTO, null);

        assertThatThrownBy(() -> titulo.registrarPagamento(new BigDecimal("0.01"), VENCIMENTO, null))
                .isInstanceOf(RegraDeNegocioException.class)
                .hasMessageContaining("quitado");
    }

    @Test
    void escalasDiferentesNaoQuebramAComparacao() {
        // 500.0 e 500.00 sao iguais em valor. Se o codigo usasse equals(), este teste falharia.
        var titulo = tituloDe("500.00");

        titulo.registrarPagamento(new BigDecimal("500.0"), VENCIMENTO, null);

        assertThat(titulo.getStatus()).isEqualTo(StatusTitulo.QUITADO);
    }

    @Test
    void vencidoDependeDaDataDeReferenciaEDoSaldo() {
        var titulo = tituloDe("1000.00");

        assertThat(titulo.vencidoEm(VENCIMENTO)).isFalse();
        assertThat(titulo.vencidoEm(VENCIMENTO.plusDays(1))).isTrue();

        titulo.registrarPagamento(new BigDecimal("1000.00"), VENCIMENTO, null);
        assertThat(titulo.vencidoEm(VENCIMENTO.plusDays(1))).isFalse();
    }

    @Test
    void listaDePagamentosNaoPodeSerAlteradaPorFora() {
        var titulo = tituloDe("1000.00");

        assertThatThrownBy(() -> titulo.getPagamentos().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void recusaValorOriginalZeradoOuNegativo() {
        assertThatThrownBy(() -> tituloDe("0.00")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tituloDe("-1.00")).isInstanceOf(IllegalArgumentException.class);
    }
}
