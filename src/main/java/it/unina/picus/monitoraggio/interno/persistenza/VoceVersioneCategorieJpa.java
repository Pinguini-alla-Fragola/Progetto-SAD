package it.unina.picus.monitoraggio.interno.persistenza;

import it.unina.picus.monitoraggio.interno.dominio.CodiceMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.LimitiCategorie;
import it.unina.picus.monitoraggio.interno.dominio.VoceCategoriaVersione;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/** Voce configurata all'interno di una versione delle categorie (#41, #181, #172). */
@Entity
@Table(name = "monitoraggio_voci_versione_categorie")
public class VoceVersioneCategorieJpa {

    @EmbeddedId
    private Id id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @MapsId("versioneId")
    @JoinColumn(name = "versione_id", nullable = false)
    private VersioneCategorieJpa versione;

    @Column(nullable = false, length = LimitiCategorie.MAX_DESCRIZIONE)
    private String descrizione;

    @Column(nullable = false, length = LimitiCategorie.MAX_DEFINIZIONE)
    private String definizione;

    @Column(nullable = false)
    private int ordine;

    /** Costruttore riservato a JPA. */
    protected VoceVersioneCategorieJpa() {}

    VoceVersioneCategorieJpa(VersioneCategorieJpa versione, VoceCategoriaVersione voce) {
        this.versione = Objects.requireNonNull(versione, "versione");
        Objects.requireNonNull(voce, "voce");
        this.id = new Id(versione.id(), voce.codice());
        this.descrizione = voce.descrizione();
        this.definizione = voce.definizione();
        this.ordine = voce.ordine();
    }

    VoceCategoriaVersione aDominio() {
        return new VoceCategoriaVersione(id.codice(), descrizione, definizione, ordine);
    }

    /** Chiave composta della voce per singola versione. */
    @Embeddable
    public static class Id implements Serializable {

        @Column(name = "versione_id", nullable = false)
        private UUID versioneId;

        @Column(name = "codice", nullable = false, length = CodiceMonitoraggio.LUNGHEZZA_MASSIMA)
        private String codice;

        /** Costruttore riservato a JPA. */
        protected Id() {}

        Id(UUID versioneId, String codice) {
            this.versioneId = Objects.requireNonNull(versioneId, "versioneId");
            this.codice = Objects.requireNonNull(codice, "codice");
        }

        String codice() {
            return codice;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Id other)) return false;
            return Objects.equals(versioneId, other.versioneId) && Objects.equals(codice, other.codice);
        }

        @Override
        public int hashCode() {
            return Objects.hash(versioneId, codice);
        }
    }

    void aggiorna(VoceCategoriaVersione voce) {
        Objects.requireNonNull(voce, "voce");
        this.descrizione = voce.descrizione();
        this.definizione = voce.definizione();
        this.ordine = voce.ordine();
    }

}
