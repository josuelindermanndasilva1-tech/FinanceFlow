package financialexplore.com.demo.titulo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * Multa e juros de um titulo em atraso.
 *
 * Funcao pura, sem estado e sem dependencia: nao precisa ser bean do Spring
 * nem ser mockada em teste. Mesma entrada, mesma saida, sempre.
 *
 * Convencao adotada: mes comercial de 30 dias, juros pro rata die.
 */
public final class CalculadoraEncargos {

    private static final int ESCALA_CALCULO = 10;
    private static final int ESCALA_MONETARIA = 2;
    private static final RoundingMode ARREDONDAMENTO = RoundingMode.HALF_UP;
    private static final BigDecimal CEM = new BigDecimal("100");
    private static final BigDecimal DIAS_DO_MES_COMERCIAL = new BigDecimal("30");

    private CalculadoraEncargos() {
        // utilitario
    }

    public static Encargos calcular(Titulo titulo, LocalDate dataReferencia) {
        BigDecimal saldo = titulo.saldo();
        long diasAtraso = ChronoUnit.DAYS.between(titulo.getVencimento(), dataReferencia);

        if (diasAtraso <= 0 || saldo.signum() <= 0) {
            BigDecimal zero = BigDecimal.ZERO.setScale(ESCALA_MONETARIA, ARREDONDAMENTO);
            return new Encargos(zero, zero, saldo.setScale(ESCALA_MONETARIA, ARREDONDAMENTO));
        }

        BigDecimal multa = saldo
                .multiply(titulo.getMultaPercentual())
                .divide(CEM, ESCALA_CALCULO, ARREDONDAMENTO)
                .setScale(ESCALA_MONETARIA, ARREDONDAMENTO);

        BigDecimal juros = saldo
                .multiply(titulo.getJurosMensalPercentual())
                .divide(CEM, ESCALA_CALCULO, ARREDONDAMENTO)
                .divide(DIAS_DO_MES_COMERCIAL, ESCALA_CALCULO, ARREDONDAMENTO)
                .multiply(BigDecimal.valueOf(diasAtraso))
                .setScale(ESCALA_MONETARIA, ARREDONDAMENTO);

        BigDecimal totalDevido = saldo.add(multa).add(juros)
                .setScale(ESCALA_MONETARIA, ARREDONDAMENTO);

        return new Encargos(multa, juros, totalDevido);
    }
}
