package financialexplore.com.demo.titulo;

import financialexplore.com.demo.parceiro.Parceiro;
import financialexplore.com.demo.parceiro.TipoParceiro;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class CalculadoraEncargosTest {

    private static final LocalDate EMISSAO = LocalDate.of(2026, 1, 10);
    private static final LocalDate VENCIMENTO = LocalDate.of(2026, 2, 10);

    private Titulo titulo(String valor, String multaPct, String jurosPct) {
        var parceiro = new Parceiro("Fornecedor Alfa", "11222333000181", TipoParceiro.FORNECEDOR);
        return new Titulo(parceiro, TipoTitulo.PAGAR, "NF-1001",
                new BigDecimal(valor), EMISSAO, VENCIMENTO,
                new BigDecimal(multaPct), new BigDecimal(jurosPct));
    }

    @Test
    void noDiaDoVencimentoNaoHaEncargo() {
        var t = titulo("10000.00", "2.00", "1.00");

        var encargos = CalculadoraEncargos.calcular(t, VENCIMENTO);

        assertThat(encargos.multa()).isEqualByComparingTo("0.00");
        assertThat(encargos.juros()).isEqualByComparingTo("0.00");
        assertThat(encargos.totalDevido()).isEqualByComparingTo("10000.00");
    }

    @Test
    void antesDoVencimentoNaoHaEncargo() {
        var t = titulo("10000.00", "2.00", "1.00");

        var encargos = CalculadoraEncargos.calcular(t, VENCIMENTO.minusDays(5));

        assertThat(encargos.multa()).isEqualByComparingTo("0.00");
        assertThat(encargos.juros()).isEqualByComparingTo("0.00");
    }

    @Test
    void quarentaECincoDiasDeAtraso() {
        // saldo 10.000; multa 2% = 200,00
        // juros 1% ao mes = 100,00/mes -> 100/30 = 3,3333333333/dia -> x45 = 149,9999999985 -> 150,00
        var t = titulo("10000.00", "2.00", "1.00");

        var encargos = CalculadoraEncargos.calcular(t, VENCIMENTO.plusDays(45));

        assertThat(encargos.multa()).isEqualByComparingTo("200.00");
        assertThat(encargos.juros()).isEqualByComparingTo("150.00");
        assertThat(encargos.totalDevido()).isEqualByComparingTo("10350.00");
    }

    @Test
    void umDiaDeAtrasoArredondaParaDuasCasas() {
        // saldo 1.000; multa 2% = 20,00
        // juros 1% ao mes = 10,00/mes -> 10/30 = 0,3333333333/dia -> x1 = 0,33
        var t = titulo("1000.00", "2.00", "1.00");

        var encargos = CalculadoraEncargos.calcular(t, VENCIMENTO.plusDays(1));

        assertThat(encargos.multa()).isEqualByComparingTo("20.00");
        assertThat(encargos.juros()).isEqualByComparingTo("0.33");
        assertThat(encargos.totalDevido()).isEqualByComparingTo("1020.33");
    }

    @Test
    void encargosIncidemSobreOSaldoNaoSobreOValorOriginal() {
        var t = titulo("10000.00", "2.00", "1.00");
        t.registrarPagamento(new BigDecimal("8000.00"), VENCIMENTO, null);

        var encargos = CalculadoraEncargos.calcular(t, VENCIMENTO.plusDays(45));

        // saldo 2.000: multa 40,00; juros 2000*1%/30*45 = 30,00
        assertThat(encargos.multa()).isEqualByComparingTo("40.00");
        assertThat(encargos.juros()).isEqualByComparingTo("30.00");
        assertThat(encargos.totalDevido()).isEqualByComparingTo("2070.00");
    }

    @Test
    void tituloQuitadoNaoGeraEncargoMesmoVencido() {
        var t = titulo("10000.00", "2.00", "1.00");
        t.registrarPagamento(new BigDecimal("10000.00"), VENCIMENTO, null);

        var encargos = CalculadoraEncargos.calcular(t, VENCIMENTO.plusDays(365));

        assertThat(encargos.multa()).isEqualByComparingTo("0.00");
        assertThat(encargos.juros()).isEqualByComparingTo("0.00");
        assertThat(encargos.totalDevido()).isEqualByComparingTo("0.00");
    }

    @Test
    void percentuaisZeradosNaoGeramEncargo() {
        var t = titulo("10000.00", "0.00", "0.00");

        var encargos = CalculadoraEncargos.calcular(t, VENCIMENTO.plusDays(90));

        assertThat(encargos.totalDevido()).isEqualByComparingTo("10000.00");
    }

    @ParameterizedTest(name = "{0} dias de atraso -> juros {1}")
    @CsvSource({
            "1,  0.33",
            "15, 5.00",
            "30, 10.00",
            "60, 20.00",
            "90, 30.00"
    })
    void jurosProRataDie(int diasAtraso, String jurosEsperado) {
        var t = titulo("1000.00", "2.00", "1.00");

        var encargos = CalculadoraEncargos.calcular(t, VENCIMENTO.plusDays(diasAtraso));

        assertThat(encargos.juros()).isEqualByComparingTo(jurosEsperado);
    }

    @Test
    void resultadoSempreComDuasCasasDecimais() {
        var t = titulo("1000.00", "2.00", "1.00");

        var encargos = CalculadoraEncargos.calcular(t, VENCIMENTO.plusDays(1));

        assertThat(encargos.multa().scale()).isEqualTo(2);
        assertThat(encargos.juros().scale()).isEqualTo(2);
        assertThat(encargos.totalDevido().scale()).isEqualTo(2);
    }
}
