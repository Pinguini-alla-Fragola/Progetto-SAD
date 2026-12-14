package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.UUID;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.comunicazioni.api.LettureComunicazioniApi;
import it.unina.picus.comunicazioni.api.LettureComunicazioniApi.SintesiComunicazione;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Le comunicazioni e i promemoria ricevuti dal Banco. Leggerli da qui non conferma la ricezione: la conferma resta un
 * gesto fatto in PICUS.
 */
@Component
class StrumentoComunicazioniRicevute extends StrumentoDiLettura {

    private static final String COMUNICAZIONE = "comunicazione";
    private static final String DA_CONFERMARE = "solo_da_confermare";

    private final LettureComunicazioniApi letture;
    private final Riferimenti riferimenti;

    StrumentoComunicazioniRicevute(LettureComunicazioniApi letture, Riferimenti riferimenti) {
        super("comunicazioni_ricevute", "Comunicazioni ricevute",
                "Elenca le comunicazioni e i promemoria ricevuti dal Banco, dal più recente, con data, numero "
                        + "di allegati e stato della conferma. Titolo, testo e allegati si leggono in PICUS. "
                        + "La consultazione da qui non conferma la ricezione.",
                conPagina(SchemaArgomenti.oggetto()
                        .identificativo(COMUNICAZIONE, "Comunicazione di cui consultare i metadati.", false)
                        .vero(DA_CONFERMARE, "true per le sole comunicazioni di cui non hai ancora confermato la "
                                + "ricezione.")),
                EnumSet.of(RuoloUtente.OPT, RuoloUtente.OPERATORE));
        this.letture = letture;
        this.riferimenti = riferimenti;
    }

    @Override
    public Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        if (argomenti.testo(COMUNICAZIONE).isPresent()) {
            return voce(letture.consulta(chiamata.identita(), argomenti.identificativo(COMUNICAZIONE)));
        }
        var ricevute = letture.ricevute(chiamata.identita(), argomenti.vero(DA_CONFERMARE, false), leggiPaginazione(argomenti));
        return Elenco.di(ricevute, elementi -> elementi.stream()
                .map(this::voce).toList());
    }

    /** I campi liberi restano nella pagina autorizzata di PICUS anche per il dettaglio. */
    private VoceRicevuta voce(SintesiComunicazione comunicazione) {
        return new VoceRicevuta(comunicazione.id(), comunicazione.promemoria(),
                Riferimenti.roma(comunicazione.inviataIl()), comunicazione.allegati(),
                comunicazione.confermataIl() != null, Riferimenti.roma(comunicazione.confermataIl()),
                riferimenti.pagina("/comunicazioni/" + comunicazione.id()));
    }

    /**
     * @param id identificativo
     * @param promemoria se è un promemoria
     * @param inviataIl data e ora dell'invio, a Roma
     * @param allegati numero degli allegati, da aprire in PICUS
     * @param confermata se hai confermato la ricezione
     * @param confermataIl quando l'hai confermata, a Roma
     * @param pagina pagina della comunicazione in PICUS
     */
    record VoceRicevuta(UUID id, boolean promemoria, OffsetDateTime inviataIl, int allegati,
            boolean confermata, OffsetDateTime confermataIl, String pagina) {
    }
}
