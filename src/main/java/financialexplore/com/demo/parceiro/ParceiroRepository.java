package financialexplore.com.demo.parceiro;

import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ParceiroRepository extends JpaRepository<Parceiro, Long> {

    Optional<Parceiro> findByDocumento(String documento);

    Page<Parceiro> findByTipo(TipoParceiro tipo, Pageable pageable);
}
