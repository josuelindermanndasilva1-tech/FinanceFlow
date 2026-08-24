package financialexplore.com.demo.shared;

/**
 * Regra de negocio violada — vira HTTP 422 no GlobalExceptionHandler.
 *
 * Nao estende nada do Spring de proposito: o dominio nao conhece o framework.
 */
public class RegraDeNegocioException extends RuntimeException {

    public RegraDeNegocioException(String mensagem) {
        super(mensagem);
    }
}
