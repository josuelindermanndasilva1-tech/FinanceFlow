package financialexplore.com.demo;

import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Base dos testes de integracao: sobe um PostgreSQL de verdade via Docker.
 *
 * Padrao "singleton container": o container e iniciado uma vez no bloco static
 * e NUNCA parado — o Ryuk o remove quando a JVM morre.
 *
 * De proposito nao usamos @Testcontainers/@Container aqui. Essa extensao para o
 * container ao fim de cada classe de teste e sobe outro na proxima, numa porta
 * nova. So que o Spring cacheia o contexto entre classes (mesma config = mesmo
 * contexto), entao o datasource continuaria apontando para o container morto e
 * a segunda classe que tocasse o banco falharia com "connection refused".
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class IntegracaoTest {

    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine");

    static {
        POSTGRES.start();
    }
}
