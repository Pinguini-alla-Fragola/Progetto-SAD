package it.unina.picus.monitoraggio.interno.persistenza;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoMonitoraggio;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Associazione immutabile di un trimestre a una versione pubblicata o legacy (#41, #181, #172). */
@Entity
@Table(name = "monitoraggio_configurazioni_trimestre")
public class ConfigurazioneTrimestreJpa {

    @EmbeddedId
    private Id id;

    @Column(name = "versione_id", nullable = false)
    private UUID versioneId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "versione_id", insertable = false, updatable = false)
    private VersioneCategorieJpa versione;

    @Column(name = "assegnata_il", nullable = false)
    private Instant assegnataIl;

    /** Costruttore riservato a JPA. */
    protected ConfigurazioneTrimestreJpa() {}

    static ConfigurazioneTrimestreJpa assegna(
        TracciatoMonitoraggio tracciato,
        Trimestre trimestre,
        VersioneCategorieJpa versione,
        Instant assegnataIl) {
        ConfigurazioneTrimestreJpa riga = new ConfigurazioneTrimestreJpa();
        riga.id = new Id(tracciato.codice(), trimestre.anno(), trimestre.numero());
        riga.versioneId = versione.id();
        riga.versione = versione;
        riga.assegnataIl = Objects.requireNonNull(assegnataIl, "assegnataIl");
        return riga;
    }

    VersioneCategorieJpa versione() {
        return versione;
    }

    Instant assegnataIl() {
        return assegnataIl;
    }

    /** Chiave primaria composta per tracciato e periodo. */
    @Embeddable
    public static class Id implements Serializable {

        @Column(name = "tracciato", nullable = false, length = 32)
        private String tracciato;

        @Column(name = "anno", nullable = false)
        private int anno;

        @Column(name = "trimestre", nullable = false)
        private int trimestre;

        /** Costruttore riservato a JPA. */
        protected Id() {}

        Id(String tracciato, int anno, int trimestre) {
            this.tracciato = Objects.requireNonNull(tracciato, "tracciato");
            this.anno = anno;
            this.trimestre = trimestre;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Id other)) return false;
            return anno == other.anno && trimestre == other.trimestre && Objects.equals(tracciato, other.tracciato);
        }

        @Override
        public int hashCode() {
            return Objects.hash(tracciato, anno, trimestre);
        }
    }
}
