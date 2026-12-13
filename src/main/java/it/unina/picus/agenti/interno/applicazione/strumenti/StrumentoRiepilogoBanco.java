package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.comunicazioni.api.LettureComunicazioniApi;
import it.unina.picus.richieste.api.ArchivioEsitiApi;
import it.unina.picus.richieste.api.ArchivioEsitiApi.RicercaArchivio;
import it.unina.picus.richieste.api.ConsultazioneRichiesteApi;
import it.unina.picus.richieste.api.ConsultazioneRichiesteApi.RicercaRichieste;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/** Un quadro della giornata del Banco: coda, richieste nuove, esiti recenti e letture mancanti delle comunicazioni. */
@Component
class StrumentoRiepilogoBanco extends StrumentoDiLettura {

    static final int GIORNI_ESITI = 30;
    static final int COMUNICAZIONI_RECENTI = 5;

    private static final Paginazione UNA = new Paginazione(0, 1);

    private final ConsultazioneRichiesteApi richieste;
    private final ArchivioEsitiApi archivio;
    private final LettureComunicazioniApi comunicazioni;
    private final Riferimenti riferimenti;
    private final Clock clock;

    StrumentoRiepilogoBanco(ConsultazioneRichiesteApi richieste, ArchivioEsitiApi archivio,
            LettureComunicazioniApi comunicazioni, Riferimenti riferimenti, Clock clock) {
        super("riepilogo_banco", "Riepilogo del Banco",
                "Dà il quadro del lavoro del Banco: richieste aperte per stato, richieste nuove dall'ultima apertura "
                        + "della coda di questo account, da quanti giorni aspetta la richiesta Creata più vecchia, "
                        + "esiti degli ultimi " + GIORNI_ESITI + " giorni e le ultime " + COMUNICAZIONI_RECENTI
                        + " comunicazioni inviate con quanti destinatari non hanno ancora confermato. Usalo "
                        + "all'inizio; per i dettagli ci sono coda_richieste, archivio_esiti e comunicazioni_inviate.",
                SchemaArgomenti.oggetto(), EnumSet.of(RuoloUtente.BANCO));
        this.richieste = richieste;
        this.archivio = archivio;
        this.comunicazioni = comunicazioni;
        this.riferimenti = riferimenti;
        this.clock = clock;
    }

    @Override
    public Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        IdentitaAutenticata banco = chiamata.identita();
        Map<String, Long> perStato = new TreeMap<>();
        richieste.codaBancoConRiferimenti(banco, new RicercaRichieste("", null, false, UNA)).perStato()
                .forEach((stato, numero) -> perStato.put(stato.name(), numero));
        Long giorniPiuVecchia = richieste.codaBanco(banco, new RicercaRichieste("", StatoRichiesta.CREATA, false, UNA))
                .elementi().stream().findFirst()
                .map(sintesi -> Riferimenti.giorni(sintesi.inviataIl(), clock.instant())).orElse(null);
        LocalDate oggi = LocalDate.now(clock.withZone(OraDiRoma.FUSO));
        var esiti = archivio.archivio(banco,
                new RicercaArchivio("", null, oggi.minusDays(GIORNI_ESITI), oggi, true, UNA)).conteggi();
        List<LetturaComunicazione> letture = comunicazioni.inviate(banco, new Paginazione(0, COMUNICAZIONI_RECENTI))
                .elementi().stream().map(comunicazione -> new LetturaComunicazione(comunicazione.id(),
                        comunicazione.titolo(), Riferimenti.roma(comunicazione.inviataIl()),
                        comunicazione.destinatari(),
                        comunicazione.confermate() == null ? 0 : comunicazione.confermate(),
                        riferimenti.pagina("/comunicazioni/" + comunicazione.id())))
                .toList();
        return new Riepilogo(perStato, perStato.values().stream().mapToLong(Long::longValue).sum(),
                richieste.contaRichiesteNuove(banco), giorniPiuVecchia,
                new EsitiRecenti(GIORNI_ESITI, esiti.confermate(), esiti.rifiutate(), esiti.annullate()), letture,
                riferimenti.pagina("/dashboard"));
    }

    /**
     * @param perStato richieste aperte per stato
     * @param aperte richieste aperte in tutto
     * @param nuove richieste Creata arrivate dopo l'ultima apertura della coda da parte di questo account
     * @param giorniRichiestaCreataPiuVecchia giorni di attesa della richiesta Creata più vecchia; {@code null} se
     *        nessuna
     * @param esiti esiti recenti
     * @param comunicazioni ultime comunicazioni inviate, con le conferme di lettura
     * @param pagina pagina di PICUS da aprire
     */
    record Riepilogo(Map<String, Long> perStato, long aperte, long nuove, Long giorniRichiestaCreataPiuVecchia,
            EsitiRecenti esiti, List<LetturaComunicazione> comunicazioni, String pagina) {
    }

    /**
     * @param giorni giorni considerati, fino a oggi
     * @param confermate richieste confermate
     * @param rifiutate richieste rifiutate
     * @param annullate richieste annullate
     */
    record EsitiRecenti(int giorni, long confermate, long rifiutate, long annullate) {
    }

    /**
     * @param id identificativo della comunicazione
     * @param titolo oggetto
     * @param inviataIl data e ora dell'invio, a Roma
     * @param destinatari destinatari
     * @param confermate destinatari che hanno confermato la ricezione
     * @param pagina pagina della comunicazione in PICUS
     */
    record LetturaComunicazione(UUID id, String titolo, OffsetDateTime inviataIl, int destinatari,
            int confermate, String pagina) {
    }
}
