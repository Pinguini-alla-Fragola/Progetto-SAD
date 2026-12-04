package it.unina.picus.richieste.interno.applicazione;

import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Comandi che la vista può proporre: quelli ammessi dallo stato della pratica e consentiti
 * all'attore. I comandi ripetono gli stessi controlli, quindi la vista non decide nulla da sola.
 */
@Service
public class AzioniConsentite {
    private final RichiestaRepository richieste;

    /**
     * @param richieste lettura delle pratiche salvate
     */
    public AzioniConsentite(RichiestaRepository richieste) {
        this.richieste = richieste;
    }

    /**
     * Calcola i comandi che l'attore può eseguire ora sulla pratica.
     *
     * @param attore identità verificata dalla sessione
     * @param richiestaId identificativo della richiesta
     * @return comandi consentiti, non modificabile; vuoto se la richiesta non esiste
     */
    @Transactional(readOnly = true)
    public Set<AzioneRichiesta> per(IdentitaAutenticata attore, UUID richiestaId) {
        return richieste.cercaPerId(richiestaId).map(pratica -> per(attore, pratica)).orElse(Set.of());
    }

    static Set<AzioneRichiesta> per(IdentitaAutenticata attore, RichiestaDiMisura pratica) {
        var soggetti = pratica.soggetti();
        var consentite = EnumSet.noneOf(AzioneRichiesta.class);
        for (var azione : pratica.statoPratica().azioniAmmesse()) {
            if (RegoleAccessoRichiesta.consente(azione, attore, soggetti)) {
                consentite.add(azione);
            }
        }
        return Collections.unmodifiableSet(consentite);
    }
}
