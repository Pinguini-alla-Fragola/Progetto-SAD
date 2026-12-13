package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.comunicazioni.api.AvvisiOperativiApi;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.AvvisoOperativo;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import it.unina.picus.richieste.api.ConsultazioneContattiApi;
import it.unina.picus.richieste.api.RichiesteApi.DettaglioContatto;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Le richieste di disponibilità ricevute da una OPT o da un operatore, come nella sezione Disponibilità: prima quelle a
 * cui si può ancora rispondere, dalla più vecchia.
 */
@Component
class StrumentoRichiesteDisponibilita extends StrumentoDiLettura {

    private static final String TUTTE = "tutte";

    private final AvvisiOperativiApi avvisi;
    private final ConsultazioneContattiApi contatti;
    private final Riferimenti riferimenti;
    private final Clock clock;

    StrumentoRichiesteDisponibilita(AvvisiOperativiApi avvisi, ConsultazioneContattiApi contatti,
            Riferimenti riferimenti, Clock clock) {
        super("richieste_disponibilita", "Richieste di disponibilità",
                "Elenca le richieste di disponibilità che il Banco ti ha inviato e a cui puoi ancora rispondere, "
                        + "dalla più vecchia: misura, comune, persona o nucleo, perché sei stato interpellato (stesso "
                        + "comune, comune vicino o a distanza) e da quanti giorni aspetta. Con tutte=true elenca anche "
                        + "quelle già risposte o ritirate, dalla più recente. La descrizione e i dati della persona "
                        + "restano in PICUS: per rispondere apri la pagina indicata.",
                conPagina(SchemaArgomenti.oggetto().vero(TUTTE,
                        "true per includere le richieste già risposte, ritirate o chiuse.")),
                EnumSet.of(RuoloUtente.OPT, RuoloUtente.OPERATORE));
        this.avvisi = avvisi;
        this.contatti = contatti;
        this.riferimenti = riferimenti;
        this.clock = clock;
    }

    @Override
    public Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        boolean tutte = argomenti.vero(TUTTE, false);
        List<UUID> ids = avvisi.elencoAvvisiOperativi(chiamata.identita()).stream()
                .filter(avviso -> avviso.tipo() == TipoAvviso.RICHIESTA_DISPONIBILITA)
                .map(AvvisoOperativo::contattoId).filter(Objects::nonNull).distinct().toList();
        List<DettaglioContatto> letti = ids.isEmpty() ? List.of()
                : contatti.consultaContatti(chiamata.identita(), ids);
        Comparator<DettaglioContatto> perInvio = Comparator.comparing(
                (DettaglioContatto dettaglio) -> dettaglio.contatto().inviatoIl(),
                Comparator.nullsLast(Comparator.naturalOrder()));
        List<DettaglioContatto> scelti = letti.stream().filter(dettaglio -> tutte || dettaglio.rispondibile())
                .sorted(tutte ? perInvio.reversed() : perInvio).toList();
        Map<String, String> comuni = riferimenti.comuni(scelti.stream().map(DettaglioContatto::comuneCodice).toList());
        var adesso = clock.instant();
        List<VoceDisponibilita> voci = scelti.stream().map(dettaglio -> {
            var contatto = dettaglio.contatto();
            boolean inAttesa = contatto.esito() == EsitoContatto.IN_ATTESA;
            String comune = dettaglio.comuneCodice() == null ? null
                    : comuni.getOrDefault(dettaglio.comuneCodice(), dettaglio.comuneCodice());
            return new VoceDisponibilita(contatto.id(), contatto.richiestaId(), dettaglio.nomeMisura(), comune,
                    dettaglio.tipoDestinatario() == null ? null : dettaglio.tipoDestinatario().name(),
                    contatto.ambito() == null ? null : contatto.ambito().name(), contatto.esito().name(),
                    dettaglio.rispondibile(), dettaglio.assegnato(), Riferimenti.roma(contatto.inviatoIl()),
                    inAttesa && contatto.inviatoIl() != null ? Riferimenti.giorni(contatto.inviatoIl(), adesso) : null,
                    riferimenti.pagina("/richieste/contatti/" + contatto.id()));
        }).toList();
        return Elenco.di(voci, pagina(argomenti));
    }

    /**
     * @param contatto identificativo della richiesta di disponibilità
     * @param richiesta identificativo della richiesta di aiuto
     * @param misura nome della misura
     * @param comune comune della richiesta
     * @param destinatario {@code PERSONA} o {@code NUCLEO}
     * @param ambito {@code STESSO_COMUNE}, {@code COMUNE_LIMITROFO} o {@code CENTRO_PICUS_A_DISTANZA}
     * @param esito {@code IN_ATTESA}, {@code DISPONIBILE}, {@code NON_DISPONIBILE} o {@code RITIRATO}
     * @param rispondibile se si può ancora rispondere
     * @param assegnato se la richiesta è stata assegnata a te
     * @param inviataIl data e ora dell'invio, a Roma
     * @param giorniInAttesa giorni dall'invio, solo se manca la risposta
     * @param pagina pagina in PICUS dove rispondere
     */
    record VoceDisponibilita(UUID contatto, UUID richiesta, String misura, String comune, String destinatario,
            String ambito, String esito, boolean rispondibile, boolean assegnato, OffsetDateTime inviataIl,
            Long giorniInAttesa, String pagina) {
    }
}
