package it.unina.picus.monitoraggio.interno.applicazione;

import java.util.UUID;

import org.springframework.stereotype.Component;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Chi rilegge il monitoraggio dopo un comando. Le schede inviate le legge il Banco e il loro autore; le regole delle
 * rettifiche il Banco, nelle impostazioni, e chi compila quel tipo di scheda, che vede se può ancora correggerla. I
 * segnali partono dopo il commit.
 */
@Component
class SegnaliMonitoraggio {

    private static final Destinatari BANCO = Destinatari.ruolo(RuoloUtente.BANCO);

    private final SegnalazioniApi segnalazioni;

    SegnaliMonitoraggio(SegnalazioniApi segnalazioni) {
        this.segnalazioni = segnalazioni;
    }

    /** Scheda inviata o rettificata. */
    void scheda(UUID schedaId, UUID autoreId) {
        segnalazioni.segnala(Argomento.MONITORAGGIO, schedaId, BANCO.e(Destinatari.account(autoreId)));
    }

    /**
     * Elenco delle figure professionali cambiato: lo rilegge il Banco, nelle impostazioni e nel monitoraggio, e chi
     * compila la scheda di un operatore.
     */
    void figure() {
        segnalazioni.segnala(Argomento.IMPOSTAZIONI, null, BANCO);
        segnalazioni.segnala(Argomento.MONITORAGGIO, null, BANCO.e(Destinatari.ruolo(RuoloUtente.OPERATORE)));
    }

    /** Regole delle rettifiche cambiate per un tipo di scheda. */
    void regole(TipoScheda tipo) {
        RuoloUtente compilatori = tipo == TipoScheda.OPT ? RuoloUtente.OPT : RuoloUtente.OPERATORE;
        segnalazioni.segnala(Argomento.IMPOSTAZIONI, null, BANCO);
        segnalazioni.segnala(Argomento.MONITORAGGIO, null, Destinatari.ruolo(compilatori));
    }
}
