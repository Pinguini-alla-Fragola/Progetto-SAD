package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.UUID;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.comunicazioni.api.LettureComunicazioniApi;
import it.unina.picus.utenze.api.RuoloUtente;

/** Le comunicazioni inviate dal Banco, con quanti destinatari hanno confermato la ricezione. Mai chi. */
@Component
class StrumentoComunicazioniInviate extends StrumentoDiLettura {

    private final LettureComunicazioniApi letture;
    private final Riferimenti riferimenti;

    StrumentoComunicazioniInviate(LettureComunicazioniApi letture, Riferimenti riferimenti) {
        super("comunicazioni_inviate", "Comunicazioni inviate",
                "Elenca le comunicazioni e i promemoria inviati dal Banco, dal più recente: oggetto, data, numero di "
                        + "destinatari, quanti hanno confermato la ricezione e quanti no, numero di allegati. Non dice "
                        + "chi non ha confermato: si vede in PICUS.",
                conPagina(SchemaArgomenti.oggetto()), EnumSet.of(RuoloUtente.BANCO));
        this.letture = letture;
        this.riferimenti = riferimenti;
    }

    @Override
    public Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        return Elenco.di(letture.inviate(chiamata.identita(), pagina(argomenti)), elementi -> elementi.stream()
                .map(comunicazione -> {
                    int confermate = comunicazione.confermate() == null ? 0 : comunicazione.confermate();
                    return new VoceInviata(comunicazione.id(), comunicazione.titolo(), comunicazione.promemoria(),
                            Riferimenti.roma(comunicazione.inviataIl()), comunicazione.destinatari(), confermate,
                            Math.max(0, comunicazione.destinatari() - confermate), comunicazione.allegati(),
                            riferimenti.pagina("/comunicazioni/" + comunicazione.id()));
                }).toList());
    }

    /**
     * @param id identificativo
     * @param titolo oggetto
     * @param promemoria se è un promemoria
     * @param inviataIl data e ora dell'invio, a Roma
     * @param destinatari destinatari
     * @param confermate destinatari che hanno confermato la ricezione
     * @param daConfermare destinatari che non l'hanno ancora confermata
     * @param allegati numero degli allegati
     * @param pagina pagina della comunicazione in PICUS
     */
    record VoceInviata(UUID id, String titolo, boolean promemoria, OffsetDateTime inviataIl, int destinatari,
            int confermate, int daConfermare, int allegati, String pagina) {
    }
}
