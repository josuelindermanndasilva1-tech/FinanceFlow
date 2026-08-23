package financialexplore.com.demo.parceiro;

import financialexplore.com.demo.IntegracaoTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ParceiroRepositoryIT extends IntegracaoTest {

    @Autowired
    ParceiroRepository repository;

    @Test
    void salvaEBuscaPorDocumento() {
        repository.save(new Parceiro("Fornecedor Alfa", "11222333000181", TipoParceiro.FORNECEDOR));

        var encontrado = repository.findByDocumento("11222333000181");

        assertThat(encontrado).isPresent();
        assertThat(encontrado.get().getNome()).isEqualTo("Fornecedor Alfa");
        assertThat(encontrado.get().getTipo()).isEqualTo(TipoParceiro.FORNECEDOR);
        assertThat(encontrado.get().getId()).isNotNull();
    }

    @Test
    void recusaDocumentoDuplicado() {
        repository.saveAndFlush(new Parceiro("Cliente Um", "99888777000166", TipoParceiro.CLIENTE));

        assertThatThrownBy(() ->
                repository.saveAndFlush(new Parceiro("Cliente Dois", "99888777000166", TipoParceiro.CLIENTE)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void recusaNomeEmBranco() {
        assertThatThrownBy(() -> new Parceiro("  ", "12345678000199", TipoParceiro.CLIENTE))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
