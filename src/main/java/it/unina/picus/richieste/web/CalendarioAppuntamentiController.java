package it.unina.picus.richieste.web;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.catalogo.api.CatalogoApi.Comune;
import it.unina.picus.richieste.api.CalendarioAppuntamentiApi;
import it.unina.picus.richieste.api.CalendarioAppuntamentiApi.Appuntamento;
import it.unina.picus.richieste.api.CalendarioAppuntamentiApi.Referente;
import it.unina.picus.richieste.api.CalendarioAppuntamentiApi.Ruolo;
import it.unina.picus.richieste.api.CalendarioAppuntamentiApi.Stato;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Modalita;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;
import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.shared.ParametriElenco;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.NomiAccountApi;
import it.unina.picus.utenze.api.RuoloUtente;

/** Calendario degli appuntamenti di operatori e OPT, letto dalla sezione «Calendario» della dashboard. */
@RestController
class CalendarioAppuntamentiController {
    static final String EROGATORE_NON_DISPONIBILE = "Erogatore non disponibile";

    private final CalendarioAppuntamentiApi calendario;
    private final NomiAccountApi utenze;
    private final ConsultazioneCatalogoApi catalogo;

    CalendarioAppuntamentiController(CalendarioAppuntamentiApi calendario, NomiAccountApi utenze,
            ConsultazioneCatalogoApi catalogo) {
        this.calendario = calendario;
        this.utenze = utenze;
        this.catalogo = catalogo;
    }

    /**
     * Appuntamenti dell'account nei giorni indicati, con i nomi di comuni ed erogatori letti in blocco. Un parametro
     * mancante o non valido riceve {@code 400} sul suo campo.
     *
     * @param attore identità verificata di una OPT o di un operatore
     * @param dal primo giorno, {@code 2026-11-30}
     * @param al ultimo giorno, non precedente a {@code dal}, entro {@link CalendarioAppuntamentiApi#GIORNI_MASSIMI}
     * @return appuntamenti in ordine di data e ora
     */
    @GetMapping(value = "/api/richieste/appuntamenti", produces = MediaType.APPLICATION_JSON_VALUE)
    List<RigaAppuntamento> appuntamenti(IdentitaAutenticata attore, @RequestParam(required = false) String dal,
            @RequestParam(required = false) String al) {
        ControlloAccesso.richiedi(attore.ruolo() == RuoloUtente.OPT || attore.ruolo() == RuoloUtente.OPERATORE,
                "Calendario riservato a OPT e operatori");
        ParametriElenco parametri = new ParametriElenco();
        LocalDate primoGiorno = parametri.data("dal", dal);
        LocalDate ultimoGiorno = parametri.data("al", al);
        if (dal == null || dal.isBlank()) {
            parametri.segnala("dal", "Indica il primo giorno");
        }
        if (al == null || al.isBlank()) {
            parametri.segnala("al", "Indica l'ultimo giorno");
        }
        parametri.verifica();
        List<Appuntamento> appuntamenti = calendario.appuntamenti(attore, primoGiorno, ultimoGiorno);

        Set<UUID> erogatori = appuntamenti.stream().map(Appuntamento::erogatoreId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<String> codici = appuntamenti.stream().map(Appuntamento::comuneCodice).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, String> nomi = erogatori.isEmpty() ? Map.of() : utenze.nomiVisualizzati(erogatori);
        Map<UUID, RuoloUtente> ruoli = erogatori.isEmpty() ? Map.of() : utenze.ruoli(erogatori);
        Map<String, Comune> comuni = codici.isEmpty() ? Map.of() : catalogo.cercaComuni(codici);
        return appuntamenti.stream().map(a -> new RigaAppuntamento(a.richiestaId(), a.ruolo(), a.stato(),
                a.dataOra(), a.modalita(), a.nomeMisura(), a.tipoDestinatario(),
                nomeComune(a.comuneCodice(), comuni), a.luogo(), erogatore(a.erogatoreId(), nomi, ruoli),
                a.referente())).toList();
    }

    /** {@return nome del comune, oppure il suo codice se il catalogo non lo risolve} */
    private static String nomeComune(String codice, Map<String, Comune> comuni) {
        Comune comune = codice == null ? null : comuni.get(codice);
        return comune == null ? codice : comune.nome();
    }

    private static Erogatore erogatore(UUID id, Map<UUID, String> nomi, Map<UUID, RuoloUtente> ruoli) {
        if (id == null) {
            return null;
        }
        return new Erogatore(nomi.getOrDefault(id, EROGATORE_NON_DISPONIBILE), ruoli.get(id));
    }

    /**
     * Appuntamento come lo mostra il calendario.
     *
     * @param richiestaId richiesta da aprire
     * @param ruolo {@code EROGATORE} se l'account lo eroga, {@code RICHIEDENTE} se ha inviato la richiesta
     * @param stato {@code CONFERMATO}, {@code PROPOSTA_DEL_BANCO} o {@code IN_ATTESA_DEL_BANCO}
     * @param dataOra data e ora dell'appuntamento
     * @param modalita {@code IN_PRESENZA} o {@code A_DISTANZA}
     * @param misura nome della misura
     * @param tipoDestinatario {@code PERSONA} o {@code NUCLEO}
     * @param comune nome del comune della richiesta
     * @param luogo luogo in presenza, altrimenti {@code null}
     * @param erogatore chi eroga, solo per la OPT richiedente
     * @param referente referente in presenza, solo per la OPT richiedente
     */
    public record RigaAppuntamento(UUID richiestaId, Ruolo ruolo, Stato stato, Instant dataOra, Modalita modalita,
            String misura, TipoDestinatario tipoDestinatario, String comune, String luogo, Erogatore erogatore,
            Referente referente) {}

    /**
     * Erogatore assegnato, come lo vede la OPT richiedente.
     *
     * @param nome nome visualizzato
     * @param ruolo {@code OPT} oppure {@code OPERATORE}, {@code null} se l'account non è più risolto
     */
    public record Erogatore(String nome, RuoloUtente ruolo) {}
}
