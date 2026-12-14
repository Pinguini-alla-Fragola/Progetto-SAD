package it.unina.picus.catalogo.interno.applicazione;

import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Chi rilegge il catalogo dopo un comando. Le misure le leggono il Banco, che le gestisce, le OPT, che le offrono, e
 * gli operatori; l'offerta di un'OPT la leggono il Banco e l'OPT stessa. I segnali partono dopo il commit.
 */
@Component
class SegnaliCatalogo {

    private static final Destinatari CHI_LEGGE_LE_MISURE = new Destinatari(
            EnumSet.of(RuoloUtente.BANCO, RuoloUtente.OPT, RuoloUtente.OPERATORE), Set.of());
    private static final Destinatari BANCO = Destinatari.ruolo(RuoloUtente.BANCO);

    private final SegnalazioniApi segnalazioni;

    SegnaliCatalogo(SegnalazioniApi segnalazioni) {
        this.segnalazioni = segnalazioni;
    }

    /** Misura creata, modificata, attivata o disattivata. */
    void misure() {
        segnalazioni.segnala(Argomento.CATALOGO, null, CHI_LEGGE_LE_MISURE);
    }

    /** Offerta dell'OPT dichiarata o ritirata. */
    void offerta(UUID optId) {
        segnalazioni.segnala(Argomento.CATALOGO, optId, BANCO.e(Destinatari.account(optId)));
    }
}
