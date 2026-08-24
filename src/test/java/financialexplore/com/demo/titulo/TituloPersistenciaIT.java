package financialexplore.com.demo.titulo;

import financialexplore.com.demo.IntegracaoTest;
import financialexplore.com.demo.parceiro.Parceiro;
import financialexplore.com.demo.parceiro.ParceiroRepository;
import financialexplore.com.demo.parceiro.TipoParceiro;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

class TituloPersistenciaIT extends IntegracaoTest {

    @Autowired
    TituloRepository tituloRepository;

    @Autowired
    ParceiroRepository parceiroRepository;

    @Test
    @Transactional
    void persisteTituloComPagamentosEmCascata() {
        var parceiro = parceiroRepository.save(
                new Parceiro("Fornecedor Beta", "22333444000155", TipoParceiro.FORNECEDOR));

        var titulo = new Titulo(parceiro, TipoTitulo.PAGAR, "NF-2002",
                new BigDecimal("10000.00"),
                LocalDate.of(2026, 1, 10), LocalDate.of(2026, 2, 10),
                new BigDecimal("2.00"), new BigDecimal("1.00"));
        titulo.registrarPagamento(new BigDecimal("3000.00"), LocalDate.of(2026, 2, 10), "parcial 1");

        var salvo = tituloRepository.saveAndFlush(titulo);

        assertThat(salvo.getId()).isNotNull();
        assertThat(salvo.getPagamentos()).hasSize(1);
        assertThat(salvo.getPagamentos().get(0).getId()).isNotNull();
        assertThat(salvo.saldo()).isEqualByComparingTo("7000.00");
        assertThat(salvo.getStatus()).isEqualTo(StatusTitulo.PARCIALMENTE_PAGO);
    }
}
