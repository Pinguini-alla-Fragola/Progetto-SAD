package it.unina.picus.agenti.web;

import java.security.Principal;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.view.RedirectView;

import it.unina.picus.agenti.interno.applicazione.ServizioClientAssistenti;
import it.unina.picus.agenti.interno.applicazione.ServizioImpostazioniAssistenti;
import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.agenti.interno.dominio.DocumentoClient;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

import jakarta.servlet.http.HttpServletResponse;

/**
 * Le pagine degli assistenti per ogni account: «Assistenti AI», che ora rimanda alla scheda del profilo o delle
 * impostazioni, e il consenso, dove l'utente decide se collegare un assistente e con quali permessi.
 */
@Controller
class PagineAssistentiController {

    /** Pagina degli assistenti collegati all'account. */
    static final String PAGINA = "/assistenti";


    private final ServizioImpostazioniAssistenti impostazioni;
    private final ServizioClientAssistenti client;
    private final AutorizzazioniAssistenti autorizzazioni;

    PagineAssistentiController(ServizioImpostazioniAssistenti impostazioni, ServizioClientAssistenti client,
            AutorizzazioniAssistenti autorizzazioni) {
        this.impostazioni = impostazioni;
        this.client = client;
        this.autorizzazioni = autorizzazioni;
    }

    /**
     * La pagina degli assistenti è diventata una scheda del profilo (OPT e operatore) o delle impostazioni (Banco):
     * i link già dati, compreso quello delle notifiche sul telefono, ci portano lì.
     */
    @GetMapping(PAGINA)
    RedirectView collegati(IdentitaAutenticata attore) {
        RedirectView scheda = new RedirectView(scheda(attore.ruolo()), true);
        scheda.setExposeModelAttributes(false);
        return scheda;
    }

    /** {@return la scheda «Assistenti AI» del ruolo} */
    static String scheda(RuoloUtente ruolo) {
        return switch (ruolo) {
            case OPT -> "/opt/dashboard?vista=assistenti#profilo";
            case OPERATORE -> "/operatore/dashboard?vista=assistenti#sicurezza";
            case BANCO -> "/banco/dashboard?vista=assistenti#impostazioni";
        };
    }

    @GetMapping(ConfigurazioneAssistenti.PAGINA_CONSENSO)
    String consenso(IdentitaAutenticata attore, Principal principale, Model modello, HttpServletResponse risposta,
            @RequestParam(name = "client_id", required = false) String clientId,
            @RequestParam(name = "state", required = false) String stato,
            @RequestParam(name = "bloccato", defaultValue = "") String bloccato) {
        modello.addAttribute("ritorno", "/" + attore.ruolo().name().toLowerCase(Locale.ROOT) + "/dashboard");
        modello.addAttribute("bloccato", TentativiNonAmmessi.MOTIVI.contains(bloccato) ? bloccato : null);
        modello.addAttribute("tentativiMassimi", ServizioImpostazioniAssistenti.TENTATIVI_PER_ACCOUNT);
        Optional<RichiestaInAttesa> richiesta = autorizzazioni.inAttesaDiConsenso(stato, principale.getName())
                .filter(inAttesa -> inAttesa.getClientId().equals(clientId))
                .flatMap(inAttesa -> client.client(clientId).flatMap(documento -> RichiestaInAttesa.da(inAttesa,
                        documento)));
        modello.addAttribute("valida", richiesta.isPresent());
        if (richiesta.isEmpty()) {
            return "assistenti/consenso";
        }
        RichiestaInAttesa trovata = richiesta.get();
        risposta.setHeader(PoliticaConsenso.INTESTAZIONE, PoliticaConsenso.per(trovata.ritorno(),
                trovata.documento().originiCompletamento()));
        modello.addAttribute("attivi", impostazioni.attivi(attore.ruolo()));
        modello.addAttribute("nome", trovata.documento().nome());
        modello.addAttribute("dominio", trovata.documento().host());
        modello.addAttribute("clientId", clientId);
        modello.addAttribute("stato", stato);
        modello.addAttribute("permessi", trovata.ambiti().stream()
                .map(ambito -> new PermessoChiesto(ambito.valore(), ambito.descrizione(), ambito == Ambito.LETTURA))
                .toList());
        return "assistenti/consenso";
    }

    /**
     * Richiesta che aspetta il consenso, con il documento del suo client.
     *
     * @param documento documento del client
     * @param ritorno indirizzo a cui il browser torna dopo la risposta
     * @param ambiti permessi chiesti; la lettura c'è sempre
     */
    private record RichiestaInAttesa(DocumentoClient documento, String ritorno, Set<Ambito> ambiti) {

        static Optional<RichiestaInAttesa> da(OAuth2AuthorizationRequest richiesta, DocumentoClient documento) {
            String ritorno = richiesta.getRedirectUri();
            if (ritorno == null && documento.redirectUris().size() == 1) {
                ritorno = documento.redirectUris().getFirst();
            }
            if (ritorno == null) {
                return Optional.empty();
            }
            Set<Ambito> ambiti = EnumSet.of(Ambito.LETTURA);
            richiesta.getScopes().stream().map(Ambito::da).flatMap(Optional::stream).forEach(ambiti::add);
            return Optional.of(new RichiestaInAttesa(documento, ritorno, ambiti));
        }
    }

    /**
     * Permesso chiesto dall'assistente.
     *
     * @param valore valore OAuth
     * @param descrizione cosa permette
     * @param obbligatorio la lettura serve sempre; le azioni si possono togliere
     */
    record PermessoChiesto(String valore, String descrizione, boolean obbligatorio) {
    }
}
