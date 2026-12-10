package it.unina.picus.utenze.interno.persistenza;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Link monouso di attivazione: oltre alla parte comune ricorda se nasce da un'importazione di OPT.
 */
@Entity
@Table(name = "utenze_token_attivazione")
public class TokenAttivazioneJpa extends TokenMonousoJpa {

    @Column(name = "da_importazione_opt", nullable = false)
    private boolean daImportazioneOpt;

    protected TokenAttivazioneJpa() {
    }

    public TokenAttivazioneJpa(UUID id, UUID accountId, String tokenHash, Instant scadenza, Instant creatoIl,
                               boolean daImportazioneOpt, long ordineEmissione) {
        super(id, accountId, tokenHash, scadenza, creatoIl, ordineEmissione);
        this.daImportazioneOpt = daImportazioneOpt;
    }

    public boolean isDaImportazioneOpt() {
        return daImportazioneOpt;
    }
}
