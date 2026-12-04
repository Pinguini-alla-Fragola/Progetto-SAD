package it.unina.picus.richieste.web;

import java.util.UUID;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;
import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.richieste.api.InvioRichiesteApi;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.richieste.api.RichiesteApi.AccordoADistanza;
import it.unina.picus.richieste.api.RichiesteApi.AccordoInPresenza;
import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.interno.applicazione.AzioniConsentite;
import it.unina.picus.richieste.interno.applicazione.ServizioAnnullamentoRichieste;

/**
 * Presenta le viste dei contatti di disponibilità. Gli endpoint di Richieste verificano
 * destinatario, permessi ed esito prima di restituire dati o registrare risposte.
 */
@Controller
class ContattiViewController {

    private final ObjectProvider<RequestMappingHandlerMapping> rotte;
    private final InvioRichiesteApi richieste;
    private final ConsultazioneCatalogoApi catalogo;
    private final UtenzeApi utenze;
    private final ServizioAnnullamentoRichieste annullamento;
    private final AzioniConsentite azioni;
    private volatile Set<String> percorsiRegistrati;
    private static final Map<StatoRichiesta, String> ETICHETTE_STATO = Map.of(
            StatoRichiesta.CREATA, "Creata", StatoRichiesta.PRESA_IN_CARICO, "Presa in carico",
            StatoRichiesta.IN_PROGRAMMAZIONE, "In programmazione", StatoRichiesta.CONFERMATA, "Confermata",
            StatoRichiesta.RIFIUTATA, "Rifiutata", StatoRichiesta.ANNULLATA, "Annullata");
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("d MMM uuuu, HH:mm", Locale.ITALIAN)
            .withZone(ZoneId.of("Europe/Rome"));

    ContattiViewController(@Qualifier("requestMappingHandlerMapping")
            ObjectProvider<RequestMappingHandlerMapping> rotte, InvioRichiesteApi richieste,
            ConsultazioneCatalogoApi catalogo, UtenzeApi utenze, ServizioAnnullamentoRichieste annullamento,
            AzioniConsentite azioni) {
        this.rotte = rotte;
        this.richieste = richieste;
        this.catalogo = catalogo;
        this.utenze = utenze;
        this.annullamento = annullamento;
        this.azioni = azioni;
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
        modello.addAttribute("dataInvio", DATA.format(dettaglio.richiesta().inviataIl()));
        modello.addAttribute("banco", identita.ruolo() == RuoloUtente.BANCO);
        // La OPT che ha inviato la richiesta ne segue l'andamento in una vista a colonna unica.
        modello.addAttribute("vistaTitolare", identita.ruolo() == RuoloUtente.OPT
                && identita.accountId().equals(dettaglio.titolareId()));
        if (dettaglio.titolareId() != null) {
            modello.addAttribute("nomeOptRichiedente", utenze.cercaAccount(dettaglio.titolareId())
                    .map(UtenzeApi.AccountSintetico::nomeVisualizzato).orElse("OPT non disponibile"));
        }
        if (dettaglio.erogatoreAssegnatoId() != null) {
            var erogatore = utenze.cercaAccount(dettaglio.erogatoreAssegnatoId());
            modello.addAttribute("nomeErogatore",
                    erogatore.map(UtenzeApi.AccountSintetico::nomeVisualizzato).orElse("Erogatore assegnato"));
            modello.addAttribute("erogatoreOpt", erogatore.filter(account -> account.ruolo() == RuoloUtente.OPT).isPresent());
        } else {
            modello.addAttribute("erogatoreOpt", false);
        }
        if (dettaglio.accordo() instanceof AccordoInPresenza accordo) {
            modello.addAttribute("accordoPresenza", accordo);
            modello.addAttribute("dataAccordo", DATA.format(accordo.dataOra()));
        } else if (dettaglio.accordo() instanceof AccordoADistanza accordo) {
            modello.addAttribute("accordoRemoto", accordo);
            modello.addAttribute("dataAccordo", DATA.format(accordo.dataOra()));
        }
        var consentite = azioni.per(identita, richiestaId);
        // La vista propone solo i comandi che il server accetterebbe ora da questo account.
        modello.addAttribute("azioni", consentite.stream().map(Enum::name).toList());
        annullamento.tappaRaggiunta(dettaglio.richiesta().stato())
                .ifPresent(tappa -> modello.addAttribute("tappa", tappa));
        if (dettaglio.richiesta().stato() == StatoRichiesta.ANNULLATA) {
            var prima = dettaglio.statoPrimaAnnullamento();
            annullamento.tappaRaggiunta(prima).ifPresent(tappa -> modello.addAttribute("tappaAnnullamento", tappa));
            if (prima != null) {
                modello.addAttribute("statoPrimaAnnullamento", ETICHETTE_STATO.get(prima));
            }
            modello.addAttribute("motivoAnnullamento", dettaglio.motivoAnnullamento());
        }
        boolean annullamentoDisponibile = endpointRegistrato("/api/richieste/{id}/annullamento")
                && consentite.contains(AzioneRichiesta.ANNULLA);
        modello.addAttribute("annullamentoDisponibile", annullamentoDisponibile);
        modello.addAttribute("motivoAnnullamentoObbligatorio",
                annullamento.motivoObbligatorio(dettaglio.richiesta().stato()));
        return "richieste/dettaglio";
    }

    @GetMapping("/richieste/contatti/{contattoId}")
    String risposta(@PathVariable UUID contattoId, IdentitaAutenticata identita, Model modello) {
        if (identita.ruolo() == RuoloUtente.BANCO) {
            throw new AccessDeniedException("Consultazione riservata all'erogatore");
        }
        impostaRitorno(identita.ruolo(), "assegnazioni", modello);
        modello.addAttribute("contattoId", contattoId);
        modello.addAttribute("contattiDisponibili", endpointRegistrato("/api/contatti-disponibilita/{contattoId}"));
        return "richieste/rispondi";
    }

    @GetMapping("/banco/richieste/{richiestaId}/contatti")
    String storico(@PathVariable UUID richiestaId, Model modello) {
        modello.addAttribute("richiestaId", richiestaId);
        modello.addAttribute("contattiDisponibili", endpointRegistrato("/api/richieste/{richiestaId}/contatti"));
        return "richieste/contatti";
    }

    /** Le pagine mostrano un errore HTML; gli endpoint API conservano il proprio contratto JSON. */
    @ExceptionHandler(RisorsaRichiesteNonTrovataException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    String richiestaNonTrovata() {
        return "error/404";
    }

    private static void impostaRitorno(RuoloUtente ruolo, String provenienza, Model modello) {
        boolean valida = switch (provenienza) {
            case "coda" -> ruolo == RuoloUtente.BANCO;
            case "mie" -> ruolo == RuoloUtente.OPT;
            case "assegnazioni" -> ruolo != RuoloUtente.BANCO;
            case "avvisi" -> true;
            default -> false;
        };
        modello.addAttribute("ritornoVista", valida ? provenienza : null);
        modello.addAttribute("dashboard", valida
                ? "/" + ruolo.name().toLowerCase(Locale.ROOT) + "/dashboard?vista=" + provenienza + "#richieste"
                : "/dashboard");
    }

    /** Le rotte non cambiano dopo l'avvio: l'elenco dei percorsi viene calcolato una sola volta. */
    private boolean endpointRegistrato(String percorso) {
        Set<String> percorsi = percorsiRegistrati;
        if (percorsi == null) {
            percorsi = rotte.getObject().getHandlerMethods().keySet().stream()
                    .flatMap(mapping -> mapping.getPatternValues().stream())
                    .collect(Collectors.toUnmodifiableSet());
            percorsiRegistrati = percorsi;
        }
        return percorsi.contains(percorso);
    }
}
