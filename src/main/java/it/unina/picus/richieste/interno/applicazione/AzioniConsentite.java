package it.unina.picus.richieste.interno.applicazione;

import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Comandi che la vista può proporre: quelli ammessi dallo stato della pratica e consentiti
 * all'attore. I comandi ripetono gli stessi controlli, quindi la vista non decide nulla da sola.
 */
final class AzioniConsentite {

    private AzioniConsentite() {
    }

    /**
     * Calcola i comandi che l'attore può eseguire ora sulla pratica.
     *
     * @param attore identità verificata dalla sessione
     * @param pratica pratica già letta
     * @return comandi consentiti, non modificabile
     */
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
