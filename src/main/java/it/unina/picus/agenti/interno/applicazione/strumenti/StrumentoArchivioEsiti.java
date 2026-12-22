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
import it.unina.picus.richieste.api.CicloRichiestaApi;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.utenze.api.RuoloUtente;

/** L'archivio delle richieste concluse del Banco, con i conteggi degli esiti. Mai i motivi. */
@Component
class StrumentoArchivioEsiti extends StrumentoDiLettura {

    private final ArchivioEsitiApi archivio;
    private final Riferimenti riferimenti;
    private final Set<String> esiti;

    StrumentoArchivioEsiti(ArchivioEsitiApi archivio, CicloRichiestaApi ciclo, Riferimenti riferimenti) {
        super("archivio_esiti", "Archivio degli esiti",
                "Elenca le richieste concluse (Confermata, Rifiutata, Annullata) con i conteggi di ogni esito per le "
                        + "stesse parole e lo stesso periodo. Per ogni richiesta: misura, comune, OPT richiedente, "
                        + "esito e data dell'esito. I motivi di rifiuto e annullamento non sono mai inclusi.",
                conPagina(conOrdine(SchemaArgomenti.oggetto()
                        .scelta("esito", "Solo le richieste con questo esito.",
                                ProiezioniRichieste.nomiStati(ciclo.esiti()), false)
                        .data("dal", "Primo giorno dell'esito, AAAA-MM-GG.", false)
                        .data("al", "Ultimo giorno dell'esito, AAAA-MM-GG.", false)
                        .ricerca("cerca", "Parole da cercare nel nome della misura, dell'OPT o del comune."), true)),
                EnumSet.of(RuoloUtente.BANCO));
        this.archivio = archivio;
        this.riferimenti = riferimenti;
        this.esiti = Set.copyOf(ProiezioniRichieste.nomiStati(ciclo.esiti()));
    }

    @Override
    public Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        StatoRichiesta esito = argomenti.scelta("esito", esiti)
                .map(ProiezioniRichieste.STATI::get).orElse(null);
        LocalDate dal = argomenti.data("dal").orElse(null);
        LocalDate al = argomenti.data("al").orElse(null);
        boolean recenti = piuRecenti(argomenti, true);
        var elenco = archivio.archivio(chiamata.identita(), new RicercaArchivio(argomenti.ricerca("cerca"),
                esito, dal, al, recenti, leggiPaginazione(argomenti)));
        List<VoceArchivio> voci = elenco.pagina().elementi();
        Map<String, String> comuni = riferimenti.comuni(voci.stream().map(VoceArchivio::comuneCodice).toList());
        Map<UUID, String> opt = riferimenti.account(chiamata.identita().accountId(), voci.stream().map(VoceArchivio::titolareId).toList());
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
