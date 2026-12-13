package it.unina.picus.monitoraggio.interno.persistenza;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import it.unina.picus.monitoraggio.interno.dominio.FiguraProfessionale;

/**
 * Riga di una figura professionale dell'elenco del Banco. La colonna {@code nome_confronto}, che rende unico il nome
 * senza badare alle maiuscole, la calcola il database (V89).
 */
@Entity
@Table(name = "monitoraggio_figure")
class FiguraJpa {

    @Id
    private UUID id;
    @Column(nullable = false, length = 80)
    private String nome;
    @Column(nullable = false)
    private int posizione;
    @Column(nullable = false)
    private boolean attiva;

    /** Costruttore riservato a JPA. */
    protected FiguraJpa() {
    }

    /**
     * @param figura figura nuova, già controllata
     * @param posizione posizione nell'elenco, da 1
     */
    FiguraJpa(FiguraProfessionale figura, int posizione) {
        this.id = figura.id();
        aggiorna(figura, posizione);
    }

    /**
     * @param figura nome e stato ricevuti
     * @param posizione posizione nell'elenco, da 1
     */
    void aggiorna(FiguraProfessionale figura, int posizione) {
        this.nome = figura.nome();
        this.attiva = figura.attiva();
        this.posizione = posizione;
    }

    UUID id() {
        return id;
    }

    FiguraProfessionale aFigura() {
        return new FiguraProfessionale(id, nome, attiva);
    }
}
