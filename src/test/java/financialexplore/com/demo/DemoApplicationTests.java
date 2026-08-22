package financialexplore.com.demo;

import org.junit.jupiter.api.Test;

class DemoApplicationTests extends IntegracaoTest {

    @Test
    void contextoSobe() {
        // Se o contexto Spring nao subir, este teste falha.
        // Isso ja valida datasource, Flyway e ddl-auto=validate juntos.
    }
}
