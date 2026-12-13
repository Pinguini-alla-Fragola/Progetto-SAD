package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.richieste.api.ArchivioEsitiApi;
import it.unina.picus.richieste.api.ArchivioEsitiApi.ConteggiArchivio;
import it.unina.picus.richieste.api.ArchivioEsitiApi.RicercaArchivio;
import it.unina.picus.richieste.api.ArchivioEsitiApi.VoceArchivio;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.utenze.api.RuoloUtente;

/** L'archivio delle richieste concluse del Banco, con i conteggi degli esiti. Mai i motivi. */
@Component
class StrumentoArchivioEsiti extends StrumentoDiLettura {

    private static final Set<StatoRichiesta> ESITI = EnumSet.of(StatoRichiesta.CONFERMATA, StatoRichiesta.RIFIUTATA,
            StatoRichiesta.ANNULLATA);

    private final ArchivioEsitiApi archivio;
    private final Riferimenti riferimenti;

    StrumentoArchivioEsiti(ArchivioEsitiApi archivio, Riferimenti riferimenti) {
        super("archivio_esiti", "Archivio degli esiti",
                "Elenca le richieste concluse (Confermata, Rifiutata, Annullata) con i conteggi di ogni esito per le "
                        + "stesse parole e lo stesso periodo. Per ogni richiesta: misura, comune, OPT richiedente, "
                        + "esito e data dell'esito. I motivi di rifiuto e annullamento non sono mai inclusi.",
                conPagina(SchemaArgomenti.oggetto()
                        .scelta("esito", "Solo le richieste con questo esito.", ProiezioniRichieste.nomiStati(ESITI),
                                false)
                        .data("dal", "Primo giorno dell'esito, AAAA-MM-GG.", false)
                        .data("al", "Ultimo giorno dell'esito, AAAA-MM-GG.", false)
                        .testo("cerca", "Parole da cercare nel nome della misura, dell'OPT o del comune.", false)
                        .scelta("ordine", "piu_recenti (predefinito) o piu_vecchie.", List.of("piu_recenti",
                                "piu_vecchie"), false)),
                EnumSet.of(RuoloUtente.BANCO));
        this.archivio = archivio;
        this.riferimenti = riferimenti;
    }

    @Override
    public Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        StatoRichiesta esito = argomenti.scelta("esito", Set.copyOf(ProiezioniRichieste.nomiStati(ESITI)))
                .map(ProiezioniRichieste.STATI::get).orElse(null);
        LocalDate dal = argomenti.data("dal").orElse(null);
        LocalDate al = argomenti.data("al").orElse(null);
        boolean recenti = argomenti.scelta("ordine", StrumentoCodaRichieste.ORDINI).map("piu_recenti"::equals)
                .orElse(true);
        var elenco = archivio.archivio(chiamata.identita(), new RicercaArchivio(argomenti.testo("cerca").orElse(""),
                esito, dal, al, recenti, pagina(argomenti)));
        List<VoceArchivio> voci = elenco.pagina().elementi();
        Map<String, String> comuni = riferimenti.comuni(voci.stream().map(VoceArchivio::comuneCodice).toList());
        Map<UUID, String> opt = riferimenti.account(voci.stream().map(VoceArchivio::titolareId).toList());
        ConteggiArchivio conteggi = elenco.conteggi();
        return new Archivio(new Conteggi(conteggi.tutti(), conteggi.confermate(), conteggi.rifiutate(),
                conteggi.annullate()), Elenco.di(elenco.pagina(), elementi -> elementi.stream().map(voce ->
                        new VoceEsito(voce.richiesta().id(), voce.richiesta().nomeMisura(),
                                comuni.getOrDefault(voce.comuneCodice(), voce.comuneCodice()),
                                opt.get(voce.titolareId()),
                                voce.richiesta().stato().name(), Riferimenti.roma(voce.esitoIl()),
                                voce.statoPrimaAnnullamento() == null ? null : voce.statoPrimaAnnullamento().name(),
                                riferimenti.pagina("/richieste/" + voce.richiesta().id())))
                        .toList()));
    }

    /**
     * @param conteggi esiti in tutto, con le stesse parole e lo stesso periodo
     * @param richieste pagina dell'archivio
     */
    record Archivio(Conteggi conteggi, Elenco<VoceEsito> richieste) {
    }

    /**
     * @param tutte richieste concluse
     * @param confermate confermate
     * @param rifiutate rifiutate
     * @param annullate annullate
     */
    record Conteggi(long tutte, long confermate, long rifiutate, long annullate) {
    }

    /**
     * @param id identificativo della richiesta
     * @param misura nome della misura
     * @param comune nome del comune
     * @param opt organizzazione che l'ha inviata
     * @param esito esito
     * @param esitoIl data e ora dell'esito, a Roma
     * @param statoPrimaAnnullamento stato in cui era quando è stata annullata
     * @param pagina pagina della richiesta in PICUS
     */
    record VoceEsito(UUID id, String misura, String comune, String opt, String esito, OffsetDateTime esitoIl,
            String statoPrimaAnnullamento, String pagina) {
    }
}
