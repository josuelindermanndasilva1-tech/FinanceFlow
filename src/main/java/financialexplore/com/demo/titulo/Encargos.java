package financialexplore.com.demo.titulo;

import java.math.BigDecimal;

/**
 * Encargos calculados numa data de referencia. Nunca persistido —
 * e sempre funcao do saldo atual e da data consultada.
 */
public record Encargos(BigDecimal multa, BigDecimal juros, BigDecimal totalDevido) {
}
