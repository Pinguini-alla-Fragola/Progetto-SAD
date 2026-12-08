package it.unina.picus.richieste.web;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.InvioRichiesteApi;
import it.unina.picus.richieste.api.RichiesteApi.AccordoADistanza;
import it.unina.picus.richieste.api.RichiesteApi.AccordoInPresenza;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.DettagliAccordo;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;
import it.unina.picus.richieste.interno.applicazione.DisponibilitaService;
import it.unina.picus.richieste.interno.applicazione.ServizioAnnullamentoRichieste;
import it.unina.picus.richieste.interno.dominio.AutoreAnnullamento;
import it.unina.picus.richieste.web.RiepilogoAnnullamentoController.Appuntamento;
import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;

/**
 * Riepilogo di una richiesta conclusa per il pannello dell'archivio del Banco: com'è finita, dopo quanto e con quanti
 * erogatori contattati, l'appuntamento e il suo referente. Per un annullamento aggiunge chi l'ha deciso e il motivo.
 */
@RestController
class RiepilogoEsitoController {
    private static final Set<StatoRichiesta> ESITI =
            Set.of(StatoRichiesta.CONFERMATA, StatoRichiesta.RIFIUTATA, StatoRichiesta.ANNULLATA);

    private final InvioRichiesteApi richieste;
    private final DisponibilitaService disponibilita;
    private final ServizioAnnullamentoRichieste annullamento;
    private final UtenzeApi utenze;
    private final ConsultazioneCatalogoApi catalogo;

    RiepilogoEsitoController(InvioRichiesteApi richieste, DisponibilitaService disponibilita,
            ServizioAnnullamentoRichieste annullamento, UtenzeApi utenze, ConsultazioneCatalogoApi catalogo) {
        this.richieste = richieste;
        this.disponibilita = disponibilita;
        this.annullamento = annullamento;
        this.utenze = utenze;
        this.catalogo = catalogo;
    }

    /**
     * Riepilogo della richiesta conclusa.
     *
     * @param attore identità verificata del Banco
     * @param id identificativo della richiesta
     * @return riepilogo con i nomi già risolti
     * @throws ConflittoRichiestaException se la richiesta non è Confermata, Rifiutata o Annullata
     */
    @GetMapping(value = "/api/richieste/{id}/esito", produces = MediaType.APPLICATION_JSON_VALUE)
    RiepilogoEsito riepilogo(IdentitaAutenticata attore, @PathVariable UUID id) {
        ControlloAccesso.richiedi(attore.ruolo() == RuoloUtente.BANCO, "Archivio riservato al Banco");
        var dettaglio = richieste.consultaRichiesta(attore, id);
        var sintesi = dettaglio.richiesta();
        if (!ESITI.contains(sintesi.stato())) {
            throw new ConflittoRichiestaException("La richiesta non è ancora conclusa");
        }
        long erogatori = disponibilita.elencoContatti(attore, id).stream()
                .map(ContattoDisponibilita::erogatoreId).distinct().count();
        AutoreAnnullamento autore = sintesi.stato() == StatoRichiesta.ANNULLATA
                ? annullamento.autoreAnnullamento(attore, id).orElse(null) : null;
        return new RiepilogoEsito(sintesi.id(), sintesi.nomeMisura(), sintesi.stato(),
                comuneConProvincia(dettaglio.comuneCodice()), dettaglio.tipoDestinatario(), dettaglio.personeNucleo(),
                nomeAccount(dettaglio.titolareId()), sintesi.inviataIl(), dettaglio.esitoIl(),
                giorniTra(sintesi.inviataIl(), dettaglio.esitoIl()), erogatori,
                nomeAccount(dettaglio.erogatoreAssegnatoId()), appuntamentoDi(dettaglio.accordo()),
                referenteDi(dettaglio.accordo()), autore, dettaglio.motivoAnnullamento(),
                dettaglio.statoPrimaAnnullamento());
    }

    private String comuneConProvincia(String codice) {
        return catalogo.cercaComune(codice)
                .map(comune -> comune.siglaProvincia() == null || comune.siglaProvincia().isBlank() ? comune.nome()
                        : comune.nome() + " (" + comune.siglaProvincia() + ")")
                .orElse(codice);
    }

    private String nomeAccount(UUID accountId) {
        if (accountId == null) {
            return null;
        }
        return utenze.cercaAccount(accountId).map(UtenzeApi.AccountSintetico::nomeVisualizzato).orElse(null);
    }

    /** {@return giorni di calendario a Roma tra invio ed esito, {@code null} se l'esito non ha data} */
    private static Long giorniTra(Instant invio, Instant esito) {
        if (invio == null || esito == null) {
            return null;
        }
        return ChronoUnit.DAYS.between(invio.atZone(OraDiRoma.FUSO).toLocalDate(),
                esito.atZone(OraDiRoma.FUSO).toLocalDate());
    }

    private static Appuntamento appuntamentoDi(DettagliAccordo accordo) {
        if (accordo instanceof AccordoInPresenza presenza) {
            return new Appuntamento(presenza.dataOra(), presenza.luogo(), false);
        }
        if (accordo instanceof AccordoADistanza distanza) {
            return new Appuntamento(distanza.dataOra(), null, true);
        }
        return null;
    }

    private static Referente referenteDi(DettagliAccordo accordo) {
        if (!(accordo instanceof AccordoInPresenza presenza)) {
            return null;
        }
        String nome = Stream.of(presenza.nomeReferente(), presenza.cognomeReferente())
                .filter(parte -> parte != null && !parte.isBlank()).collect(Collectors.joining(" "));
        return new Referente(nome.isEmpty() ? null : nome, presenza.telefonoReferente());
    }

    /**
     * Riepilogo dell'esito.
     *
     * @param richiestaId richiesta conclusa
     * @param nomeMisura misura richiesta
     * @param stato esito: Confermata, Rifiutata o Annullata
     * @param comune comune della richiesta, con la sigla della provincia
     * @param tipoDestinatario persona o nucleo
     * @param personeNucleo persone del nucleo, se indicate
     * @param optRichiedente nome della OPT richiedente
     * @param inviataIl invio della richiesta
     * @param esitoIl istante dell'esito, {@code null} se precede lo storico delle transizioni
     * @param giorniAllEsito giorni di calendario tra invio ed esito, {@code null} senza la data dell'esito
     * @param erogatoriContattati erogatori diversi a cui il Banco ha chiesto disponibilità
     * @param erogatore nome dell'erogatore assegnato, se c'era
     * @param appuntamento appuntamento concordato, se c'era
     * @param referente referente dell'appuntamento in presenza, se c'era
     * @param autore chi ha annullato, solo per le annullate e se registrato
     * @param motivo motivo dell'annullamento, se indicato
     * @param statoPrimaAnnullamento stato da cui la richiesta è stata annullata, se noto
     */
    public record RiepilogoEsito(UUID richiestaId, String nomeMisura, StatoRichiesta stato, String comune,
            TipoDestinatario tipoDestinatario, Integer personeNucleo, String optRichiedente, Instant inviataIl,
            Instant esitoIl, Long giorniAllEsito, long erogatoriContattati, String erogatore, Appuntamento appuntamento,
            Referente referente, AutoreAnnullamento autore, String motivo, StatoRichiesta statoPrimaAnnullamento) {}

    /**
     * Referente dell'appuntamento in presenza.
     *
     * @param nome nome e cognome
     * @param telefono recapito telefonico
     */
    public record Referente(String nome, String telefono) {}
}
