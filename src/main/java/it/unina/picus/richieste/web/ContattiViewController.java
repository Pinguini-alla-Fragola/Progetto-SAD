package it.unina.picus.richieste.web;

import static it.unina.picus.richieste.web.PresentazionePratica.DATA;
import static it.unina.picus.richieste.web.PresentazionePratica.DATA_DISCORSIVA;
import static it.unina.picus.richieste.web.PresentazionePratica.GIORNO;
import static it.unina.picus.richieste.web.PresentazionePratica.GIORNO_SETTIMANA;
import static it.unina.picus.richieste.web.PresentazionePratica.MESE_ANNO;
import static it.unina.picus.richieste.web.PresentazionePratica.ORA;
import static it.unina.picus.richieste.web.PresentazionePratica.articolo;
import static it.unina.picus.richieste.web.PresentazionePratica.destinatario;
import static it.unina.picus.richieste.web.PresentazionePratica.impronta;
import static it.unina.picus.richieste.web.PresentazionePratica.modalitaIncontro;
import static it.unina.picus.richieste.web.PresentazionePratica.segnoPasso;
import static it.unina.picus.richieste.web.PresentazionePratica.titoloAnnullata;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.Locale;
import java.util.Map;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.utenze.api.NomiAccountApi;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.richieste.api.ConsultazioneRichiesteApi;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Trattativa;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.richieste.api.RichiesteApi.AccordoADistanza;
import it.unina.picus.richieste.api.RichiesteApi.AccordoInPresenza;
import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.DettagliAccordo;
import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;
import it.unina.picus.richieste.interno.applicazione.DisponibilitaService;
import it.unina.picus.richieste.interno.applicazione.EtichetteStato;
import it.unina.picus.richieste.interno.dominio.StatiPratica;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.interno.applicazione.ServizioVistaPratica;
import it.unina.picus.richieste.interno.applicazione.ServizioVistaPratica.VistaPratica;
import it.unina.picus.shared.OraDiRoma;

/**
 * Presenta le viste dei contatti di disponibilità. Gli endpoint di Richieste verificano
 * destinatario, permessi ed esito prima di restituire dati o registrare risposte.
 */
@Controller
class ContattiViewController {

    private final ConsultazioneRichiesteApi richieste;
    private final ConsultazioneCatalogoApi catalogo;
    private final UtenzeApi utenze;
    private final ServizioVistaPratica viste;
    private final DisponibilitaService disponibilita;
    private final NomiAccountApi nomi;
    private final Clock orologio;

    ContattiViewController(ConsultazioneRichiesteApi richieste, ConsultazioneCatalogoApi catalogo, UtenzeApi utenze,
            ServizioVistaPratica viste, DisponibilitaService disponibilita, NomiAccountApi nomi, Clock orologio) {
        this.richieste = richieste;
        this.catalogo = catalogo;
        this.utenze = utenze;
        this.viste = viste;
        this.disponibilita = disponibilita;
        this.nomi = nomi;
        this.orologio = orologio;
    }

    /** Area dell'account, per mostrare in ogni vista il menu delle sue sezioni. */
    @ModelAttribute("area")
    String area(IdentitaAutenticata identita) {
        return identita.ruolo().name().toLowerCase(Locale.ROOT);
    }

    /** Carica i valori di catalogo ammessi per l'invio della OPT. */
    @GetMapping("/richieste/nuova")
    String nuova(IdentitaAutenticata identita, Model modello) {
        if (identita.ruolo() != RuoloUtente.OPT) {
            throw new AccessDeniedException("Invio riservato alle OPT");
        }
        modello.addAttribute("misure", catalogo.elencoMisureAttive());
        modello.addAttribute("comuni", catalogo.elencoComuni());
        modello.addAttribute("utenteId", identita.accountId());
        return "richieste/nuova";
    }

    /**
     * Pagina della richiesta, composta da una sola lettura della pratica: lo stato mostrato e i comandi proposti si
     * riferiscono alla stessa versione.
     */
    @GetMapping("/richieste/{richiestaId}")
    String dettaglio(@PathVariable UUID richiestaId, @RequestParam(name = "da", defaultValue = "") String provenienza,
            IdentitaAutenticata identita, Model modello) {
        return componiDettaglio(richiestaId, provenienza, identita, modello);
    }

    /**
     * Impronta della pagina di una richiesta, senza comporre l'HTML (#441). Il browser la confronta con quella scritta
     * nella pagina quando si riallinea: stessi controlli di accesso e stesso modello della pagina, quindi a dati uguali
     * la stessa impronta.
     */
    @GetMapping(path = "/richieste/{richiestaId}/impronta", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    ResponseEntity<ImprontaPagina> improntaDettaglio(@PathVariable UUID richiestaId,
            @RequestParam(name = "da", defaultValue = "") String provenienza, IdentitaAutenticata identita,
            Model modello) {
        componiDettaglio(richiestaId, provenienza, identita, modello);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new ImprontaPagina((String) modello.getAttribute("impronta")));
    }

    /** Impronta dei dati della pagina di una richiesta, come in {@code data-impronta}. */
    record ImprontaPagina(String impronta) {
    }

    /** Compone il modello della pagina di una richiesta e ne restituisce il template. */
    private String componiDettaglio(UUID richiestaId, String provenienza, IdentitaAutenticata identita, Model modello) {
        var vista = viste.vista(identita, richiestaId);
        var dettaglio = vista.dettaglio();
        var stato = dettaglio.richiesta().stato();
        modello.addAttribute("richiestaId", richiestaId);
        impostaRitorno(identita.ruolo(), provenienza, modello);
        modello.addAttribute("dettaglio", dettaglio);
        modello.addAttribute("richiesta", dettaglio.richiesta());
        aggiungiComune(dettaglio.comuneCodice(), modello);
        modello.addAttribute("destinatario", destinatario(dettaglio.tipoDestinatario(), dettaglio.personeNucleo()));
        modello.addAttribute("dataInvio", DATA.format(dettaglio.richiesta().inviataIl()));
        if (dettaglio.esitoIl() != null) {
            // Confermata, rifiutata o annullata: l'istante viene dallo storico dei cambi di stato.
            modello.addAttribute("etichettaEsito", EtichetteStato.di(stato));
            modello.addAttribute("dataEsito", DATA.format(dettaglio.esitoIl()));
        }
        modello.addAttribute("banco", identita.ruolo() == RuoloUtente.BANCO);
        modello.addAttribute("segnoPasso", segnoPasso(stato));
        // La OPT che ha inviato la richiesta ne segue l'andamento in una pagina sua (dettaglio-titolare).
        boolean vistaTitolare = identita.ruolo() == RuoloUtente.OPT
                && identita.accountId().equals(dettaglio.titolareId());
        modello.addAttribute("vistaTitolare", vistaTitolare);
        aggiungiSoggetti(dettaglio, modello);
        if (identita.ruolo() == RuoloUtente.BANCO) {
            aggiungiCoordinamento(vista, modello);
        }
        aggiungiAccordo(dettaglio.accordo(), modello);
        var scambio = vista.trattativa();
        modello.addAttribute("trattativa", scambio != null);
        modello.addAttribute("modalitaIncontro", modalitaIncontro(dettaglio.accordo(),
                scambio != null ? scambio.modalita() : null));
        // La vista propone solo i comandi che il server accetterebbe ora da questo account.
        modello.addAttribute("azioni", vista.azioni().stream().map(Enum::name).toList());
        aggiungiTappe(vista, modello);
        modello.addAttribute("motivoAnnullamento", dettaglio.motivoAnnullamento());
        modello.addAttribute("annullamentoDisponibile", vista.azioni().contains(AzioneRichiesta.ANNULLA));
        modello.addAttribute("motivoAnnullamentoObbligatorio", vista.motivoAnnullamentoObbligatorio());
        aggiungiDate(dettaglio.esitoIl(), dettaglio.accordo(), modello);
        if (vistaTitolare && stato == StatoRichiesta.ANNULLATA) {
            modello.addAttribute("titoloAnnullata", titoloAnnullata(vista.autoreAnnullamento()));
        }
        aggiungiImpronta(scambio, modello);
        return vistaTitolare ? "richieste/dettaglio-titolare" : "richieste/dettaglio";
    }

    private void aggiungiComune(String codice, Model modello) {
        var comuneCatalogo = catalogo.cercaComune(codice);
        modello.addAttribute("comune", comuneCatalogo.map(c -> c.nome()).orElse(codice));
        modello.addAttribute("comuneTerritorio", comuneCatalogo.map(c -> c.descrizioneTerritoriale()).orElse(""));
        modello.addAttribute("comuneIstat", comuneCatalogo
                .map(c -> c.codiceIstat() != null ? c.codiceIstat() : "").orElse(""));
        modello.addAttribute("comuneConProvincia", comuneCatalogo.map(PresentazionePratica::comuneConProvincia)
                .orElse(codice));
    }

    /** Nomi della OPT richiedente e dell'erogatore assegnato, se l'attore li vede. */
    private void aggiungiSoggetti(RichiestaDettaglio dettaglio, Model modello) {
        if (dettaglio.titolareId() != null) {
            modello.addAttribute("nomeOptRichiedente", utenze.cercaAccount(dettaglio.titolareId())
                    .map(UtenzeApi.AccountSintetico::nomeVisualizzato).orElse("OPT non disponibile"));
        }
        if (dettaglio.erogatoreAssegnatoId() != null) {
            var erogatore = utenze.cercaAccount(dettaglio.erogatoreAssegnatoId());
            modello.addAttribute("nomeErogatore", erogatore
                    .map(UtenzeApi.AccountSintetico::nomeVisualizzato).orElse("Erogatore assegnato"));
            modello.addAttribute("tipoErogatore", erogatore.map(account -> account.ruolo() == RuoloUtente.OPERATORE
                    ? "Operatore del Banco" : "OPT").orElse(null));
            erogatore.ifPresent(account -> modello.addAttribute("ruoloErogatore", account.ruolo().name()));
        }
    }

    private static void aggiungiAccordo(DettagliAccordo accordo, Model modello) {
        if (accordo instanceof AccordoInPresenza presenza) {
            modello.addAttribute("accordoPresenza", presenza);
            modello.addAttribute("dataAccordo", DATA.format(presenza.dataOra()));
        } else if (accordo instanceof AccordoADistanza distanza) {
            modello.addAttribute("accordoRemoto", distanza);
            modello.addAttribute("dataAccordo", DATA.format(distanza.dataOra()));
        }
    }

    /**
     * Tappe della barra di avanzamento: quella dello stato corrente, quella raggiunta prima dell'annullamento e quella
     * in cui si è fermata una pratica chiusa senza appuntamento.
     */
    private static void aggiungiTappe(VistaPratica vista, Model modello) {
        if (vista.tappa() != null) {
            modello.addAttribute("tappa", vista.tappa());
        }
        if (vista.tappaAnnullamento() != null) {
            modello.addAttribute("tappaAnnullamento", vista.tappaAnnullamento());
        }
        // Stato precedente e motivo esistono solo per le pratiche annullate.
        var prima = vista.dettaglio().statoPrimaAnnullamento();
        if (prima != null) {
            modello.addAttribute("statoPrimaAnnullamento", EtichetteStato.di(prima));
        }
        if (vista.tappaChiusura() != null) {
            modello.addAttribute("tappaChiusura", vista.tappaChiusura());
            modello.addAttribute("etichettaChiusura", EtichetteStato.di(vista.dettaglio().richiesta().stato()));
        }
    }

    /**
     * «Aggiungi al calendario» del tagliando: l'appuntamento confermato come evento {@code .ics}, per chi può
     * consultare la richiesta. Prima della conferma, o dopo l'annullamento, non c'è un appuntamento da salvare.
     */
    @GetMapping("/richieste/{richiestaId}/appuntamento.ics")
    ResponseEntity<byte[]> calendario(@PathVariable UUID richiestaId, IdentitaAutenticata identita) {
        var dettaglio = richieste.consultaRichiesta(identita, richiestaId);
        if (!StatiPratica.di(dettaglio.richiesta().stato()).appuntamentoInVigore() || dettaglio.accordo() == null) {
            throw new RisorsaRichiesteNonTrovataException();
        }
        byte[] evento = CalendarioAppuntamento.evento(richiestaId, dettaglio.richiesta().nomeMisura(),
                dettaglio.accordo(), orologio.instant()).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "calendar", StandardCharsets.UTF_8))
                .contentLength(evento.length)
                .cacheControl(CacheControl.noStore().cachePrivate())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("appuntamento-picus.ics").build().toString())
                .body(evento);
    }

    /**
     * Scrive l'impronta dei dati della pagina (#441). Le proposte di appuntamento le legge il browser: ne entra la
     * revisione, che cresce a ogni proposta e a ogni assenso.
     */
    private static void aggiungiImpronta(Trattativa scambio, Model modello) {
        var dati = new HashMap<>(modello.asMap());
        if (scambio != null) {
            dati.put("revisioneProposte", scambio.revisione());
        }
        modello.addAttribute("impronta", impronta(dati));
    }

    /**
     * Richiesta di disponibilità vista dall'erogatore contattato: la stessa pagina della richiesta, con la domanda
     * «Puoi erogare…?» al posto del lavoro. Mostra solo i dati minimi del contatto (ADR-003); la risposta e i suoi
     * cambiamenti li segue lo script.
     */
    @GetMapping("/richieste/contatti/{contattoId}")
    String risposta(@PathVariable UUID contattoId, IdentitaAutenticata identita, Model modello) {
        if (identita.ruolo() == RuoloUtente.BANCO) {
            throw new AccessDeniedException("Consultazione riservata all'erogatore");
        }
        var dettaglio = disponibilita.consultaContatto(identita, contattoId);
        var contatto = dettaglio.contatto();
        impostaRitorno(identita.ruolo(), "assegnazioni", modello);
        modello.addAttribute("contattoId", contattoId);
        modello.addAttribute("richiestaId", contatto.richiestaId());
        modello.addAttribute("nomeMisura", dettaglio.nomeMisura());
        var comuneCatalogo = catalogo.cercaComune(dettaglio.comuneCodice());
        modello.addAttribute("comune", comuneCatalogo.map(c -> c.nome()).orElse(dettaglio.comuneCodice()));
        modello.addAttribute("comuneConProvincia", comuneCatalogo
                .map(c -> c.siglaProvincia() != null ? c.nome() + " (" + c.siglaProvincia() + ")" : c.nome())
                .orElse(dettaglio.comuneCodice()));
        modello.addAttribute("destinatario", destinatario(dettaglio.tipoDestinatario(), null));
        modello.addAttribute("persona", dettaglio.tipoDestinatario() == TipoDestinatario.NUCLEO
                ? "un nucleo familiare" : "una persona");
        if (contatto.inviatoIl() != null) {
            modello.addAttribute("ricevuta", DATA.format(contatto.inviatoIl()));
        }
        boolean distanza = contatto.ambito() == AmbitoContatto.CENTRO_PICUS_A_DISTANZA;
        modello.addAttribute("aDistanza", distanza);
        modello.addAttribute("modalitaIncontro", distanza ? "A distanza" : "In presenza");
        modello.addAttribute("vicinanza", switch (contatto.ambito()) {
            case STESSO_COMUNE -> "Lo stesso della tua sede";
            case COMUNE_LIMITROFO -> "Vicino alla tua sede";
            case null, default -> null;
        });
        boolean daRispondere = dettaglio.rispondibile() && contatto.esito() == EsitoContatto.IN_ATTESA;
        modello.addAttribute("esito", contatto.esito().name());
        modello.addAttribute("daRispondere", daRispondere);
        modello.addAttribute("assegnato", dettaglio.assegnato());
        modello.addAttribute("passo", passoContatto(daRispondere, dettaglio.assegnato(), contatto.esito()));
        return "richieste/rispondi";
    }

    /**
     * Chiave del passo mostrato in alto nella pagina del contatto. I testi di ogni passo sono in {@code disponibilita.js}
     * ({@code PASSI_CONTATTO}), che li aggiorna dopo una risposta senza ricaricare la pagina.
     */
    static String passoContatto(boolean daRispondere, boolean assegnato, EsitoContatto esito) {
        if (assegnato) {
            return "assegnato";
        }
        if (daRispondere) {
            return "daRispondere";
        }
        return switch (esito) {
            case DISPONIBILE, NON_DISPONIBILE, RITIRATO -> esito.name();
            case IN_ATTESA -> "chiuso";
        };
    }

    @GetMapping("/banco/richieste/{richiestaId}/contatti")
    String storico(@PathVariable UUID richiestaId, Model modello) {
        modello.addAttribute("richiestaId", richiestaId);
        return "richieste/contatti";
    }

    /** Le pagine mostrano un errore HTML; gli endpoint API conservano il proprio contratto JSON. */
    @ExceptionHandler(RisorsaRichiesteNonTrovataException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    String richiestaNonTrovata() {
        return "error/404";
    }

    /**
     * Contatti della pratica e attesa in coda, che il Banco vede nel riepilogo e nel prossimo passo.
     */
    private void aggiungiCoordinamento(VistaPratica vista, Model modello) {
        var contatti = vista.contatti();
        var erogatori = contatti.stream().map(ContattoDisponibilita::erogatoreId).collect(Collectors.toSet());
        modello.addAttribute("contatti", StoricoContattiVista.di(contatti,
                erogatori.isEmpty() ? Map.of() : nomi.nomiVisualizzati(erogatori)));
        if (vista.inCodaDaPrendere()) {
            long giorni = ChronoUnit.DAYS.between(vista.dettaglio().richiesta().inviataIl().atZone(OraDiRoma.FUSO)
                    .toLocalDate(), orologio.instant().atZone(OraDiRoma.FUSO).toLocalDate());
            modello.addAttribute("attesaInCoda", giorni <= 0 ? "In coda da oggi"
                    : giorni == 1 ? "In coda da ieri" : "In coda da " + giorni + " giorni");
        }
    }

    /**
     * Date scritte per esteso, ora di Roma: l'esito e il tagliando dell'appuntamento, con il giorno della settimana,
     * il giorno grande, mese e anno e l'ora sulla matrice.
     */
    private static void aggiungiDate(Instant esitoIl, DettagliAccordo accordo, Model modello) {
        if (esitoIl != null) {
            modello.addAttribute("quandoEsito", DATA_DISCORSIVA.format(esitoIl));
            modello.addAttribute("articoloEsito", articolo(esitoIl));
        }
        Instant appuntamento = switch (accordo) {
            case AccordoInPresenza presenza -> presenza.dataOra();
            case AccordoADistanza distanza -> distanza.dataOra();
            case null -> null;
        };
        if (appuntamento != null) {
            modello.addAttribute("settimanaAccordo", GIORNO_SETTIMANA.format(appuntamento));
            modello.addAttribute("giornoAccordo", GIORNO.format(appuntamento));
            modello.addAttribute("meseAccordo", MESE_ANNO.format(appuntamento));
            modello.addAttribute("oraAccordo", ORA.format(appuntamento));
            modello.addAttribute("quandoAccordo", DATA_DISCORSIVA.format(appuntamento));
            modello.addAttribute("articoloAccordo", articolo(appuntamento));
        }
    }

    private static void impostaRitorno(RuoloUtente ruolo, String provenienza, Model modello) {
        boolean valida = switch (provenienza) {
            case "coda", "archivio" -> ruolo == RuoloUtente.BANCO;
            case "mie" -> ruolo == RuoloUtente.OPT;
            case "assegnazioni", "calendario" -> ruolo != RuoloUtente.BANCO;
            case "avvisi" -> true;
            default -> false;
        };
        modello.addAttribute("ritornoVista", valida ? provenienza : null);
        String dashboard = "/dashboard";
        if (valida) {
            String area = "/" + ruolo.name().toLowerCase(Locale.ROOT) + "/dashboard";
            // Il calendario è una sezione a sé; le altre provenienze sono viste della sezione Richieste.
            dashboard = "calendario".equals(provenienza) ? area + "#calendario"
                    : area + "?vista=" + provenienza + "#richieste";
        }
        modello.addAttribute("dashboard", dashboard);
    }
}
