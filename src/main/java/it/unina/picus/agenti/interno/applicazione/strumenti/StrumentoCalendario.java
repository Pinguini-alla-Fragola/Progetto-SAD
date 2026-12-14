package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.agenti.interno.applicazione.StrumentoNonEseguibileException;
import it.unina.picus.richieste.api.CalendarioAppuntamentiApi;
import it.unina.picus.richieste.api.CalendarioAppuntamentiApi.Appuntamento;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Gli appuntamenti dell'account fra due date, come nel calendario di PICUS. Luogo, referente ed erogatore restano in
 * PICUS.
 */
@Component
class StrumentoCalendario extends StrumentoDiLettura {

    static final int GIORNI_PREDEFINITI = 30;

    private final CalendarioAppuntamentiApi calendario;
    private final Riferimenti riferimenti;
    private final Clock clock;

    StrumentoCalendario(CalendarioAppuntamentiApi calendario, Riferimenti riferimenti, Clock clock) {
        super("calendario", "Calendario degli appuntamenti",
                "Elenca gli appuntamenti fra due date, al massimo " + CalendarioAppuntamentiApi.GIORNI_MASSIMI
                        + " giorni (senza date: da oggi per " + GIORNI_PREDEFINITI + " giorni). Per ogni "
                        + "appuntamento: giorno e ora a Roma, stato (CONFERMATO, PROPOSTA_DEL_BANCO, "
                        + "IN_ATTESA_DEL_BANCO), modalità, misura, comune, persona o nucleo, e se la richiesta la "
                        + "eroghi tu (EROGATORE) o l'hai inviata tu (RICHIEDENTE). Luogo e referente si leggono in "
                        + "PICUS.",
                SchemaArgomenti.oggetto()
                        .data("dal", "Primo giorno, AAAA-MM-GG.", false)
                        .data("al", "Ultimo giorno, AAAA-MM-GG.", false),
                EnumSet.of(RuoloUtente.OPT, RuoloUtente.OPERATORE));
        this.calendario = calendario;
        this.riferimenti = riferimenti;
        this.clock = clock;
    }

    @Override
    public Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        LocalDate dal = argomenti.data("dal").orElseGet(() -> LocalDate.now(clock.withZone(OraDiRoma.FUSO)));
        LocalDate al = argomenti.data("al").orElseGet(() -> dal.plusDays(GIORNI_PREDEFINITI - 1L));
        if (al.isBefore(dal) || ChronoUnit.DAYS.between(dal, al) >= CalendarioAppuntamentiApi.GIORNI_MASSIMI) {
            throw new StrumentoNonEseguibileException("Scegli un periodo di al massimo "
                    + CalendarioAppuntamentiApi.GIORNI_MASSIMI + " giorni, con al non prima di dal.");
        }
        List<Appuntamento> appuntamenti = calendario.appuntamenti(chiamata.identita(), dal, al);
        Map<String, String> comuni = riferimenti.comuni(appuntamenti.stream().map(Appuntamento::comuneCodice)
                .toList());
        return new Calendario(dal, al, appuntamenti.stream().map(appuntamento -> new VoceAppuntamento(
                appuntamento.richiestaId(), Riferimenti.roma(appuntamento.dataOra()), appuntamento.stato().name(),
                appuntamento.ruolo().name(), appuntamento.modalita() == null ? null : appuntamento.modalita().name(),
                appuntamento.nomeMisura(), comuni.getOrDefault(appuntamento.comuneCodice(),
                        appuntamento.comuneCodice()),
                appuntamento.tipoDestinatario() == null ? null : appuntamento.tipoDestinatario().name(),
                riferimenti.pagina("/richieste/" + appuntamento.richiestaId()))).toList());
    }

    /**
     * @param dal primo giorno
     * @param al ultimo giorno
     * @param appuntamenti appuntamenti in ordine di data e ora
     */
    record Calendario(LocalDate dal, LocalDate al, List<VoceAppuntamento> appuntamenti) {
    }

    /**
     * @param richiesta identificativo della richiesta
     * @param dataOra giorno e ora a Roma
     * @param stato {@code CONFERMATO}, {@code PROPOSTA_DEL_BANCO} o {@code IN_ATTESA_DEL_BANCO}
     * @param ruolo {@code EROGATORE} se la eroghi tu, {@code RICHIEDENTE} se l'hai inviata tu
     * @param modalita {@code IN_PRESENZA} o {@code A_DISTANZA}
     * @param misura nome della misura
     * @param comune nome del comune
     * @param destinatario {@code PERSONA} o {@code NUCLEO}
     * @param pagina pagina della richiesta in PICUS
     */
    record VoceAppuntamento(UUID richiesta, OffsetDateTime dataOra, String stato, String ruolo, String modalita,
            String misura, String comune, String destinatario, String pagina) {
    }
}
