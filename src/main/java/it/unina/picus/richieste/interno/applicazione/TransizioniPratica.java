package it.unina.picus.richieste.interno.applicazione;

import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.interno.dominio.OrigineTransizione;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.richieste.interno.dominio.Transizione;

import java.time.Instant;
import java.util.Optional;

import org.springframework.stereotype.Component;

/**
 * Unico punto che salva un cambio di stato: verifica l'arco, scrive stato e storico se la pratica bloccata è ancora
 * nello stato letto, altrimenti risponde con un conflitto, e prepara il segnale per i browser collegati.
 */
@Component
class TransizioniPratica {
    private final RichiestaRepository richieste;
    private final SegnaliRichieste segnali;

    TransizioniPratica(RichiestaRepository richieste, SegnaliRichieste segnali) {
        this.richieste = richieste;
        this.segnali = segnali;
    }

    /**
     * Applica la transizione calcolata dal comando sulla pratica bloccata.
     *
     * @param prima pratica letta sotto lock
     * @param dopo pratica calcolata dal comando
     * @param origine chi ha dato il comando e quando
     * @return istante registrato nello storico; vuoto se la pratica era già nello stato di arrivo
     * @throws IllegalStateException se il cambio di stato non è un arco del ciclo di vita
     * @throws ConflittoRichiestaException se nel frattempo la pratica ha cambiato stato
     */
    Optional<Instant> applica(RichiestaDiMisura prima, RichiestaDiMisura dopo, OrigineTransizione origine) {
        if (!Transizione.tra(prima, dopo).cambiaStato()) {
            return Optional.empty();
        }
        if (!richieste.aggiorna(prima.stato(), dopo, origine)) {
            throw new ConflittoRichiestaException("La pratica è cambiata nel frattempo");
        }
        segnali.pratica(dopo);
        return Optional.of(origine.avvenutaIl());
    }
}
