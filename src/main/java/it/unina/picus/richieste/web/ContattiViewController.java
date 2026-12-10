package it.unina.picus.richieste.web;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ExceptionHandler;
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
import it.unina.picus.richieste.api.InvioRichiesteApi;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Modalita;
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
import it.unina.picus.richieste.interno.applicazione.AzioniConsentite;
import it.unina.picus.richieste.interno.applicazione.DisponibilitaService;
import it.unina.picus.richieste.interno.applicazione.ServizioAnnullamentoRichieste;
import it.unina.picus.richieste.interno.dominio.AutoreAnnullamento;

/**
 * Presenta le viste dei contatti di disponibilità. Gli endpoint di Richieste verificano
 * destinatario, permessi ed esito prima di restituire dati o registrare risposte.
 */
@Controller
class ContattiViewController {

    private final InvioRichiesteApi richieste;
    private final ConsultazioneCatalogoApi catalogo;
    private final UtenzeApi utenze;
    private final ServizioAnnullamentoRichieste annullamento;
    private final AzioniConsentite azioni;
    private final DisponibilitaService disponibilita;
    private final NomiAccountApi nomi;
    private final ProposteAppuntamentoApi proposte;
    private final Clock orologio;
    private static final Map<StatoRichiesta, String> ETICHETTE_STATO = Map.of(
            StatoRichiesta.CREATA, "Creata", StatoRichiesta.PRESA_IN_CARICO, "Presa in carico",
            StatoRichiesta.IN_PROGRAMMAZIONE, "In programmazione", StatoRichiesta.CONFERMATA, "Confermata",
            StatoRichiesta.RIFIUTATA, "Rifiutata", StatoRichiesta.ANNULLATA, "Annullata");
    private static final ZoneId ROMA = ZoneId.of("Europe/Rome");
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("d MMM uuuu, HH:mm", Locale.ITALIAN)
            .withZone(ROMA);
    /** «5 nov 2026 alle 18:20» e le parti del tagliando dell'appuntamento: «giovedì», «17», «dicembre 2026», «10:30». */
    private static final DateTimeFormatter DATA_DISCORSIVA = formato("d MMM uuuu 'alle' HH:mm");
    private static final DateTimeFormatter GIORNO = formato("d");
    private static final DateTimeFormatter MESE_ANNO = formato("MMMM uuuu");
    private static final DateTimeFormatter GIORNO_SETTIMANA = formato("EEEE");
    private static final DateTimeFormatter ORA = formato("HH:mm");
    /** Attributi del modello che cambiano con l'ora della lettura e non con i dati: restano fuori dall'impronta. */
    private static final Set<String> FUORI_IMPRONTA = Set.of("attesaInCoda");

    ContattiViewController(InvioRichiesteApi richieste, ConsultazioneCatalogoApi catalogo, UtenzeApi utenze,
            ServizioAnnullamentoRichieste annullamento, AzioniConsentite azioni, DisponibilitaService disponibilita,
            NomiAccountApi nomi, ProposteAppuntamentoApi proposte, Clock orologio) {
        this.richieste = richieste;
        this.catalogo = catalogo;
        this.utenze = utenze;
        this.annullamento = annullamento;
        this.azioni = azioni;
        this.disponibilita = disponibilita;
        this.nomi = nomi;
        this.proposte = proposte;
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

    /** Consulta tramite il caso d'uso, che filtra i dati e controlla il legame con la pratica. */
    @GetMapping("/richieste/{richiestaId}")
    String dettaglio(@PathVariable UUID richiestaId, @RequestParam(name = "da", defaultValue = "") String provenienza,
            IdentitaAutenticata identita, Model modello) {
        var dettaglio = richieste.consultaRichiesta(identita, richiestaId);
        modello.addAttribute("richiestaId", richiestaId);
        impostaRitorno(identita.ruolo(), provenienza, modello);
        modello.addAttribute("dettaglio", dettaglio);
        modello.addAttribute("richiesta", dettaglio.richiesta());
        var comuneCatalogo = catalogo.cercaComune(dettaglio.comuneCodice());
        modello.addAttribute("comune", comuneCatalogo
                .map(c -> c.nome()).orElse(dettaglio.comuneCodice()));
        modello.addAttribute("comuneTerritorio", comuneCatalogo
                .map(c -> c.descrizioneTerritoriale()).orElse(""));
        modello.addAttribute("comuneIstat", comuneCatalogo
                .map(c -> c.codiceIstat() != null ? c.codiceIstat() : "").orElse(""));
        modello.addAttribute("comuneConProvincia", comuneCatalogo
                .map(c -> c.siglaProvincia() != null ? c.nome() + " (" + c.siglaProvincia() + ")" : c.nome())
                .orElse(dettaglio.comuneCodice()));
        modello.addAttribute("destinatario", destinatario(dettaglio.tipoDestinatario(), dettaglio.personeNucleo()));
        modello.addAttribute("dataInvio", DATA.format(dettaglio.richiesta().inviataIl()));
        if (dettaglio.esitoIl() != null) {
            // Confermata, rifiutata o annullata: l'istante viene dallo storico dei cambi di stato.
            modello.addAttribute("etichettaEsito", ETICHETTE_STATO.get(dettaglio.richiesta().stato()));
            modello.addAttribute("dataEsito", DATA.format(dettaglio.esitoIl()));
        }
        modello.addAttribute("banco", identita.ruolo() == RuoloUtente.BANCO);
        modello.addAttribute("segnoPasso", segnoPasso(dettaglio.richiesta().stato()));
        // La OPT che ha inviato la richiesta ne segue l'andamento in una pagina sua (dettaglio-titolare).
        boolean vistaTitolare = identita.ruolo() == RuoloUtente.OPT
                && identita.accountId().equals(dettaglio.titolareId());
        modello.addAttribute("vistaTitolare", vistaTitolare);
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
        if (identita.ruolo() == RuoloUtente.BANCO) {
            aggiungiCoordinamento(identita, richiestaId, dettaglio.richiesta().stato(),
                    dettaglio.richiesta().inviataIl(), modello);
        }
        if (dettaglio.accordo() instanceof AccordoInPresenza accordo) {
            modello.addAttribute("accordoPresenza", accordo);
            modello.addAttribute("dataAccordo", DATA.format(accordo.dataOra()));
        } else if (dettaglio.accordo() instanceof AccordoADistanza accordo) {
            modello.addAttribute("accordoRemoto", accordo);
            modello.addAttribute("dataAccordo", DATA.format(accordo.dataOra()));
        }
        // Le proposte di appuntamento (#398) riguardano solo il Banco e l'erogatore assegnato, in programmazione.
        boolean trattativa = dettaglio.richiesta().stato() == StatoRichiesta.IN_PROGRAMMAZIONE
                && (identita.ruolo() == RuoloUtente.BANCO
                        || identita.accountId().equals(dettaglio.erogatoreAssegnatoId()));
        modello.addAttribute("trattativa", trattativa);
        var scambio = trattativa ? proposte.consulta(identita, richiestaId) : null;
        modello.addAttribute("modalitaIncontro", modalitaIncontro(dettaglio.accordo(),
                scambio != null ? scambio.modalita() : null));
        var consentite = azioni.per(identita, richiestaId);
        // La vista propone solo i comandi che il server accetterebbe ora da questo account.
        modello.addAttribute("azioni", consentite.stream().map(Enum::name).toList());
        annullamento.tappaRaggiunta(dettaglio.richiesta().stato())
                .ifPresent(tappa -> modello.addAttribute("tappa", tappa));
        // Stato precedente e motivo esistono solo per le pratiche annullate.
        var prima = dettaglio.statoPrimaAnnullamento();
        annullamento.tappaRaggiunta(prima).ifPresent(tappa -> modello.addAttribute("tappaAnnullamento", tappa));
        if (prima != null) {
            modello.addAttribute("statoPrimaAnnullamento", ETICHETTE_STATO.get(prima));
        }
        tappaChiusura(dettaglio.richiesta().stato(), prima, dettaglio.erogatoreAssegnatoId()).ifPresent(tappa -> {
            modello.addAttribute("tappaChiusura", tappa);
            modello.addAttribute("etichettaChiusura", ETICHETTE_STATO.get(dettaglio.richiesta().stato()));
        });
        modello.addAttribute("motivoAnnullamento", dettaglio.motivoAnnullamento());
        modello.addAttribute("annullamentoDisponibile", consentite.contains(AzioneRichiesta.ANNULLA));
        modello.addAttribute("motivoAnnullamentoObbligatorio",
                annullamento.motivoObbligatorio(dettaglio.richiesta().stato()));
        aggiungiDate(dettaglio.esitoIl(), dettaglio.accordo(), modello);
        if (vistaTitolare && dettaglio.richiesta().stato() == StatoRichiesta.ANNULLATA) {
            modello.addAttribute("titoloAnnullata",
                    titoloAnnullata(annullamento.autoreAnnullamento(identita, richiestaId).orElse(null)));
        }
        aggiungiImpronta(scambio, modello);
        return vistaTitolare ? "richieste/dettaglio-titolare" : "richieste/dettaglio";
    }

    /**
     * «Aggiungi al calendario» del tagliando: l'appuntamento confermato come evento {@code .ics}, per chi può
     * consultare la richiesta. Prima della conferma, o dopo l'annullamento, non c'è un appuntamento da salvare.
     */
    @GetMapping("/richieste/{richiestaId}/appuntamento.ics")
    ResponseEntity<byte[]> calendario(@PathVariable UUID richiestaId, IdentitaAutenticata identita) {
        var dettaglio = richieste.consultaRichiesta(identita, richiestaId);
        if (dettaglio.richiesta().stato() != StatoRichiesta.CONFERMATA || dettaglio.accordo() == null) {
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
     * Impronta dei dati che la pagina mostra, scritta in {@code data-impronta} (#441). Riassume gli attributi del
     * modello, tranne quelli che cambiano con l'ora della lettura come «In coda da 3 giorni»: due letture degli stessi
     * dati danno la stessa impronta, senza token, orari della lettura o altri valori di una sola risposta. Il browser
     * la confronta con quella di una rilettura in background per riallinearsi senza ricaricare una pagina che non è
     * cambiata. Un attributo che dipende dall'ora va aggiunto a {@link #FUORI_IMPRONTA}.
     *
     * @param attributi attributi del modello della pagina
     * @return impronta esadecimale
     */
    static String impronta(Map<String, ?> attributi) {
        MessageDigest sintesi;
        try {
            sintesi = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException assente) {
            throw new IllegalStateException("SHA-256 non disponibile", assente);
        }
        new TreeMap<>(attributi).forEach((nome, valore) -> {
            if (!FUORI_IMPRONTA.contains(nome) && !nome.startsWith(BindingResult.MODEL_KEY_PREFIX)) {
                sintesi.update((nome + '=' + valore + '\n').getBytes(StandardCharsets.UTF_8));
            }
        });
        return HexFormat.of().formatHex(sintesi.digest());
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
        modello.addAttribute("esito", contatto.esito().name());
        modello.addAttribute("daRispondere", dettaglio.rispondibile() && contatto.esito() == EsitoContatto.IN_ATTESA);
        modello.addAttribute("assegnato", dettaglio.assegnato());
        return "richieste/rispondi";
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
    private void aggiungiCoordinamento(IdentitaAutenticata banco, UUID richiestaId, StatoRichiesta stato,
            Instant inviataIl, Model modello) {
        var contatti = disponibilita.elencoContatti(banco, richiestaId);
        var erogatori = contatti.stream().map(ContattoDisponibilita::erogatoreId).collect(Collectors.toSet());
        modello.addAttribute("contatti", StoricoContattiVista.di(contatti,
                erogatori.isEmpty() ? Map.of() : nomi.nomiVisualizzati(erogatori)));
        if (stato == StatoRichiesta.CREATA) {
            long giorni = ChronoUnit.DAYS.between(inviataIl.atZone(ROMA).toLocalDate(),
                    orologio.instant().atZone(ROMA).toLocalDate());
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

    /** {@return icona della fascia del prossimo passo: la richiesta, la ricerca, il calendario, la spunta o la croce} */
    static String segnoPasso(StatoRichiesta stato) {
        return switch (stato) {
            case CREATA -> "requests";
            case PRESA_IN_CARICO -> "people";
            case IN_PROGRAMMAZIONE -> "calendar";
            case CONFERMATA -> "check";
            case RIFIUTATA, ANNULLATA -> "close";
        };
    }

    /**
     * {@return «In presenza» o «A distanza»: dall'accordo se c'è, altrimenti dalla trattativa; {@code null} se la
     * pagina non lo sa}
     */
    static String modalitaIncontro(DettagliAccordo accordo, Modalita trattativa) {
        return switch (accordo) {
            case AccordoInPresenza _ -> "In presenza";
            case AccordoADistanza _ -> "A distanza";
            case null -> switch (trattativa) {
                case IN_PRESENZA -> "In presenza";
                case A_DISTANZA -> "A distanza";
                case null -> null;
            };
        };
    }

    /**
     * Titolo dell'esito per la OPT titolare, secondo chi ha annullato la richiesta.
     *
     * @param autore autore letto dallo storico; {@code null} se l'annullamento precede lo storico
     * @return «Hai annullato la richiesta», «Il Banco ha annullato la richiesta» e così via; senza autore resta neutro
     */
    static String titoloAnnullata(AutoreAnnullamento autore) {
        return switch (autore) {
            case OPT_RICHIEDENTE -> "Hai annullato la richiesta";
            case BANCO -> "Il Banco ha annullato la richiesta";
            case EROGATORE -> "L’erogatore ha annullato la richiesta";
            case AUTOMATICO -> "Richiesta annullata automaticamente";
            case null -> "Richiesta annullata";
        };
    }

    /** {@return «il » davanti al giorno, «l’» davanti all'8 e all'11: «il 5 nov», «l’8 nov»} */
    static String articolo(Instant istante) {
        int giorno = istante.atZone(ROMA).getDayOfMonth();
        return giorno == 8 || giorno == 11 ? "l’" : "il ";
    }

    private static DateTimeFormatter formato(String schema) {
        return DateTimeFormatter.ofPattern(schema, Locale.ITALIAN).withZone(ROMA);
    }

    /** {@return «Persona», «Nucleo familiare» o «Nucleo familiare · N persone», come nella testata} */
    static String destinatario(TipoDestinatario tipo, Integer persone) {
        if (tipo != TipoDestinatario.NUCLEO) {
            return "Persona";
        }
        if (persone == null) {
            return "Nucleo familiare";
        }
        return "Nucleo familiare · " + persone + (persone == 1 ? " persona" : " persone");
    }

    /**
     * Tappa in cui si è fermata una pratica chiusa senza appuntamento: per l'annullata quella raggiunta prima
     * dell'annullamento, per la rifiutata la ricerca o la programmazione, secondo che l'erogatore fosse già assegnato.
     */
    private OptionalInt tappaChiusura(StatoRichiesta stato, StatoRichiesta prima, UUID erogatoreAssegnato) {
        return switch (stato) {
            case ANNULLATA -> annullamento.tappaRaggiunta(prima);
            case RIFIUTATA -> OptionalInt.of(erogatoreAssegnato != null ? 2 : 1);
            default -> OptionalInt.empty();
        };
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
