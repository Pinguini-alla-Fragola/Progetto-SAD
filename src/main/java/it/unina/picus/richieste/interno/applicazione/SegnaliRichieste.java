package it.unina.picus.richieste.interno.applicazione;

import org.springframework.stereotype.Component;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Chi rilegge cosa dopo un comando sulle richieste (#440). Ogni account del Banco vede tutte le richieste; la OPT
 * titolare e l'erogatore assegnato vedono la propria; l'erogatore interpellato vede i propri contatti. I segnali
 * partono dopo il commit del comando.
 */
@Component
class SegnaliRichieste {

    private static final Destinatari BANCO = Destinatari.ruolo(RuoloUtente.BANCO);

    private final SegnalazioniApi segnalazioni;

    public SegnaliRichieste(SegnalazioniApi segnalazioni) {
        this.segnalazioni = segnalazioni;
    }

    /** Richiesta inviata, cambiata di stato o annullata: la rileggono il Banco, la titolare e l'erogatore assegnato. */
    void pratica(RichiestaDiMisura richiesta) {
        segnalazioni.segnala(Argomento.RICHIESTE, richiesta.id(),
                BANCO.e(Destinatari.account(richiesta.titolareId(), richiesta.erogatoreId())));
    }

    /** Proposta o assenso sull'appuntamento: lo scambio è tra il Banco e l'erogatore assegnato. */
    void trattativa(RichiestaDiMisura richiesta) {
        segnalazioni.segnala(Argomento.RICHIESTE, richiesta.id(),
                BANCO.e(Destinatari.account(richiesta.erogatoreId())));
    }

    /**
     * Contatto inviato, ritirato o con risposta: l'erogatore interpellato rilegge i suoi contatti, il Banco la
     * richiesta, che mostra i contatti.
     */
    void contatto(ContattoDisponibilita contatto) {
        segnalazioni.segnala(Argomento.CONTATTI, contatto.id(), Destinatari.account(contatto.erogatoreId()));
        segnalazioni.segnala(Argomento.RICHIESTE, contatto.richiestaId(), BANCO);
    }

    /** Privacy dei dati cambiata: la rilegge il Banco nelle impostazioni. */
    void impostazioni() {
        segnalazioni.segnala(Argomento.IMPOSTAZIONI, null, BANCO);
    }
}
