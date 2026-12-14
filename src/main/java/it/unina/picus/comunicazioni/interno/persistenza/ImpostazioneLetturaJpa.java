package it.unina.picus.comunicazioni.interno.persistenza;

import java.time.Instant;
import java.util.UUID;

import it.unina.picus.comunicazioni.interno.dominio.ImpostazioneLettura;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Unica riga dell'impostazione sulla conferma di lettura; si modifica solo con la revisione letta. */
@Entity
@Table(name = "comunicazioni_impostazione_lettura")
class ImpostazioneLetturaJpa {
    /** Identificativo dell'unica riga, fissato dalla migrazione. */
    static final short RIGA = 1;

    @Id
    private Short id;

    @Column(nullable = false)
    private boolean confermaAllApertura;

    @Column(nullable = false)
    private long versioneRecord;

    private Instant aggiornataIl;

    private UUID aggiornataDa;

    protected ImpostazioneLetturaJpa() {
        // richiesto da JPA
    }

    ImpostazioneLettura comeDominio() {
        return new ImpostazioneLettura(confermaAllApertura, versioneRecord, aggiornataIl);
    }
}
