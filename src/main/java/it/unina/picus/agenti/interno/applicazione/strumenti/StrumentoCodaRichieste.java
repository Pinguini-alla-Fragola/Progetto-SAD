package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.richieste.api.CicloRichiestaApi;
import it.unina.picus.richieste.api.ConsultazioneRichiesteApi;
import it.unina.picus.richieste.api.ConsultazioneRichiesteApi.RicercaRichieste;
import it.unina.picus.richieste.api.ConsultazioneRichiesteApi.VoceCodaBanco;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.utenze.api.RuoloUtente;

/** La coda delle richieste aperte del Banco, come nella pagina Richieste. */
@Component
class StrumentoCodaRichieste extends StrumentoDiLettura {

    private final ConsultazioneRichiesteApi richieste;
    private final Riferimenti riferimenti;
    private final Clock clock;
    private final Set<String> aperte;

    StrumentoCodaRichieste(ConsultazioneRichiesteApi richieste, CicloRichiestaApi ciclo, Riferimenti riferimenti,
            Clock clock) {
        super("coda_richieste", "Coda delle richieste",
                "Elenca le richieste aperte (Creata, Presa in carico, In programmazione) che il Banco deve "
                        + "coordinare, in ordine di arrivo salvo ordine=piu_recenti, con i conteggi per stato di tutta "
                        + "la coda. Per ogni richiesta: misura, comune, persona o nucleo, stato, giorni in coda, OPT "
                        + "richiedente, se c'è una descrizione e le azioni possibili ora. La descrizione non è mai "
                        + "inclusa: si legge solo in PICUS.",
                conPagina(conOrdine(SchemaArgomenti.oggetto()
                        .scelta("stato", "Solo le richieste in questo stato.",
                                ProiezioniRichieste.nomiStati(ciclo.aperti()), false)
                        .ricerca("cerca", "Parole da cercare nel nome della misura, dell'OPT o del comune."), false)),
                EnumSet.of(RuoloUtente.BANCO));
        this.richieste = richieste;
        this.riferimenti = riferimenti;
        this.clock = clock;
        this.aperte = Set.copyOf(ProiezioniRichieste.nomiStati(ciclo.aperti()));
    }

    @Override
    public Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        StatoRichiesta stato = argomenti.scelta("stato", aperte)
                .map(ProiezioniRichieste.STATI::get).orElse(null);
        boolean recenti = piuRecenti(argomenti, false);
        var coda = richieste.codaBancoConRiferimenti(chiamata.identita(),
                new RicercaRichieste(argomenti.ricerca("cerca"), stato, recenti, leggiPaginazione(argomenti)));
        List<VoceCodaBanco> voci = coda.voci().elementi();
        Map<UUID, RichiestaDettaglio> dettagli = ProiezioniRichieste.dettagli(richieste, chiamata.identita(),
                voci.stream().map(voce -> voce.richiesta().id()).toList());
        Map<String, String> comuni = riferimenti.comuni(voci.stream().map(VoceCodaBanco::comuneCodice).toList());
        Map<UUID, String> opt = riferimenti.account(chiamata.identita().accountId(), voci.stream().map(VoceCodaBanco::titolareId).toList());
        Instant adesso = clock.instant();
        Map<String, Long> perStato = new TreeMap<>();
        coda.perStato().forEach((chiave, numero) -> perStato.put(chiave.name(), numero));
        return new Coda(perStato, Elenco.di(coda.voci(), elementi -> elementi.stream().map(voce -> new VoceCoda(
                voce.richiesta().id(), voce.richiesta().nomeMisura(),
                comuni.getOrDefault(voce.comuneCodice(), voce.comuneCodice()),
                ProiezioniRichieste.destinatario(dettagli.get(voce.richiesta().id())),
                voce.richiesta().stato().name(), voce.richiesta().etichettaStato(),
                Riferimenti.roma(voce.richiesta().inviataIl()), Riferimenti.giorni(voce.richiesta().inviataIl(),
                        adesso),
                opt.get(voce.titolareId()),
                ProiezioniRichieste.descrizionePresente(dettagli.get(voce.richiesta().id())),
                voce.azioni().stream().map(Enum::name).sorted().toList(),
                riferimenti.pagina("/richieste/" + voce.richiesta().id()))).toList()));
    }

    /**
     * @param perStato richieste aperte per stato, in tutta la coda
     * @param richieste pagina della coda
     */
    record Coda(Map<String, Long> perStato, Elenco<VoceCoda> richieste) {
    }

    /**
     * @param id identificativo della richiesta
     * @param misura nome della misura
     * @param comune nome del comune
     * @param destinatario {@code PERSONA} o {@code NUCLEO}
     * @param stato stato
     * @param etichettaStato stato come lo mostra PICUS
     * @param inviataIl data e ora dell'invio, a Roma
     * @param giorniInCoda giorni interi dall'invio
     * @param opt organizzazione che ha inviato la richiesta
     * @param descrizionePresente se la richiesta ha una descrizione, da leggere in PICUS
     * @param azioni azioni che il Banco può fare ora in PICUS
     * @param pagina pagina della richiesta in PICUS
     */
    record VoceCoda(UUID id, String misura, String comune, String destinatario, String stato, String etichettaStato,
            OffsetDateTime inviataIl, long giorniInCoda, String opt, Boolean descrizionePresente, List<String> azioni,
            String pagina) {
    }
}
