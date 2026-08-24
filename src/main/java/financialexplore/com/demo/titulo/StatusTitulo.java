package financialexplore.com.demo.titulo;

/**
 * VENCIDO nao esta aqui de proposito: estar vencido depende da data da
 * consulta, entao e calculado (Titulo#vencidoEm), nunca armazenado.
 */
public enum StatusTitulo {
    ABERTO,
    PARCIALMENTE_PAGO,
    QUITADO
}
