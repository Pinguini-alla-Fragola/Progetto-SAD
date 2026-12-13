package it.unina.picus.monitoraggio.interno.persistenza;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

/** Riga di una figura professionale dichiarata in una scheda, con le sue ore (V89). */
@Entity
@Table(name = "monitoraggio_schede_figure")
@IdClass(OreFiguraJpa.Chiave.class)
class OreFiguraJpa {

    @Id
    @Column(name = "scheda_id")
    private UUID schedaId;
    @Id
    @Column(name = "figura_id")
    private UUID figuraId;
    @Column(nullable = false)
    private BigDecimal ore;

    /** Costruttore riservato a JPA. */
    protected OreFiguraJpa() {
    }

    /**
     * @param schedaId scheda che dichiara la figura
     * @param figuraId figura dichiarata
     * @param ore ore del trimestre in questa figura
     */
    OreFiguraJpa(UUID schedaId, UUID figuraId, BigDecimal ore) {
        this.schedaId = schedaId;
        this.figuraId = figuraId;
        this.ore = ore;
    }

    UUID figuraId() {
        return figuraId;
    }

    void cambiaOre(BigDecimal ore) {
        this.ore = ore;
    }

    /** Chiave composta: una figura compare una volta sola in una scheda. */
    static class Chiave implements Serializable {

        private static final long serialVersionUID = 1L;

        private UUID schedaId;
        private UUID figuraId;

        /** Costruttore riservato a JPA. */
        protected Chiave() {
        }

        @Override
        public boolean equals(Object altro) {
            return altro instanceof Chiave chiave && Objects.equals(schedaId, chiave.schedaId)
                    && Objects.equals(figuraId, chiave.figuraId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(schedaId, figuraId);
        }
    }
}
