package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.richieste.api.ConsultazioneRichiesteApi;
import it.unina.picus.richieste.api.ConsultazioneRichiesteApi.RicercaRichieste;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.utenze.api.RuoloUtente;

/** Le richieste inviate dalla OPT, come nella pagina Le mie richieste. */
@Component
class StrumentoMieRichieste extends StrumentoDiLettura {

    private final ConsultazioneRichiesteApi richieste;
    private final Riferimenti riferimenti;

    StrumentoMieRichieste(ConsultazioneRichiesteApi richieste, Riferimenti riferimenti) {
        super("mie_richieste", "Le mie richieste",
                "Elenca le richieste di aiuto inviate dalla tua organizzazione, dalla più recente salvo "
                        + "ordine=piu_vecchie: misura, comune, persona o nucleo, stato, data di invio e se ha un "
                        + "esito. La descrizione non è mai inclusa.",
                conPagina(SchemaArgomenti.oggetto()
                        .scelta("stato", "Solo le richieste in questo stato.",
                                ProiezioniRichieste.nomiStati(EnumSet.allOf(StatoRichiesta.class)), false)
                        .testo("cerca", "Parole da cercare nel nome della misura.", false)
                        .scelta("ordine", "piu_recenti (predefinito) o piu_vecchie.", List.of("piu_recenti",
                                "piu_vecchie"), false)),
                EnumSet.of(RuoloUtente.OPT));
        this.richieste = richieste;
        this.riferimenti = riferimenti;
    }

    @Override
    public Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        StatoRichiesta stato = argomenti.scelta("stato", ProiezioniRichieste.STATI.keySet())
                .map(ProiezioniRichieste.STATI::get).orElse(null);
        boolean recenti = argomenti.scelta("ordine", StrumentoCodaRichieste.ORDINI).map("piu_recenti"::equals)
                .orElse(true);
        var pagina = richieste.elencoRichiesteOpt(chiamata.identita(),
                new RicercaRichieste(argomenti.testo("cerca").orElse(""), stato, recenti, pagina(argomenti)));
        Map<UUID, RichiestaDettaglio> dettagli = ProiezioniRichieste.dettagli(richieste, chiamata.identita(),
                pagina.elementi().stream().map(RichiestaSintesi::id).toList());
        Map<String, String> comuni = riferimenti.comuni(dettagli.values().stream()
                .map(RichiestaDettaglio::comuneCodice).toList());
        return Elenco.di(pagina, elementi -> elementi.stream().map(sintesi -> {
            RichiestaDettaglio dettaglio = dettagli.get(sintesi.id());
            String codice = dettaglio == null ? null : dettaglio.comuneCodice();
            return new VoceRichiesta(sintesi.id(), sintesi.nomeMisura(),
                    codice == null ? null : comuni.getOrDefault(codice, codice),
                    ProiezioniRichieste.destinatario(dettaglio), sintesi.stato().name(), sintesi.etichettaStato(),
                    Riferimenti.roma(sintesi.inviataIl()), sintesi.esito(),
                    riferimenti.pagina("/richieste/" + sintesi.id()));
        }).toList());
    }

    /**
     * @param id identificativo della richiesta
     * @param misura nome della misura
     * @param comune nome del comune
     * @param destinatario {@code PERSONA} o {@code NUCLEO}
     * @param stato stato
     * @param etichettaStato stato come lo mostra PICUS
     * @param inviataIl data e ora dell'invio, a Roma
     * @param esito se la richiesta è conclusa
     * @param pagina pagina della richiesta in PICUS
     */
    record VoceRichiesta(UUID id, String misura, String comune, String destinatario, String stato,
            String etichettaStato, OffsetDateTime inviataIl, boolean esito, String pagina) {
    }
}
