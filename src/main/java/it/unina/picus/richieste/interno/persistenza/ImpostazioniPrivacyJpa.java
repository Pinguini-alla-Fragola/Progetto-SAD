package it.unina.picus.richieste.interno.persistenza;

import java.time.Instant;
import java.util.UUID;

import it.unina.picus.richieste.interno.dominio.ImpostazioniPrivacy;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Unica riga dell'impostazione del Banco sulla privacy delle descrizioni; si modifica solo con la revisione letta. */
@Entity
@Table(name = "richieste_impostazioni_privacy")
public class ImpostazioniPrivacyJpa {
    /** Identificativo dell'unica riga, fissato dalla migrazione. */
    static final short RIGA = 1;

    @Id
    private Short id;

    @Column(nullable = false)
    private boolean oscuramentoAttivo;

    @Column(nullable = false)
    private long versioneRecord;

    private Instant aggiornataIl;

    private UUID aggiornataDa;

    protected ImpostazioniPrivacyJpa() {
        // richiesto da JPA
    }

    ImpostazioniPrivacy comeDominio() {
        return new ImpostazioniPrivacy(oscuramentoAttivo, versioneRecord, aggiornataIl);
    }
}
