package financialexplore.com.demo.parceiro;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "parceiro")
public class Parceiro {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 150)
    private String nome;

    @Column(nullable = false, length = 20, unique = true)
    private String documento;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TipoParceiro tipo;

    /** Exigido pelo JPA. Nao usar no codigo da aplicacao. */
    protected Parceiro() {
    }

    public Parceiro(String nome, String documento, TipoParceiro tipo) {
        if (nome == null || nome.isBlank()) {
            throw new IllegalArgumentException("Nome do parceiro e obrigatorio.");
        }
        if (documento == null || documento.isBlank()) {
            throw new IllegalArgumentException("Documento do parceiro e obrigatorio.");
        }
        if (tipo == null) {
            throw new IllegalArgumentException("Tipo do parceiro e obrigatorio.");
        }
        this.nome = nome.trim();
        this.documento = documento.trim();
        this.tipo = tipo;
    }

    public void alterarNome(String novoNome) {
        if (novoNome == null || novoNome.isBlank()) {
            throw new IllegalArgumentException("Nome do parceiro e obrigatorio.");
        }
        this.nome = novoNome.trim();
    }

    public Long getId() {
        return id;
    }

    public String getNome() {
        return nome;
    }

    public String getDocumento() {
        return documento;
    }

    public TipoParceiro getTipo() {
        return tipo;
    }
}
