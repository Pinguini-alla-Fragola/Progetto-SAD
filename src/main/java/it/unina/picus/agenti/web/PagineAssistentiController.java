package it.unina.picus.agenti.web;

import java.security.Principal;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import it.unina.picus.agenti.interno.applicazione.ConfermaAzioni;
import it.unina.picus.agenti.interno.applicazione.ConfermaAzioni.AzioneInAttesa;
import it.unina.picus.agenti.interno.applicazione.ServizioClientAssistenti;
import it.unina.picus.agenti.interno.applicazione.ServizioCollegamenti;
import it.unina.picus.agenti.interno.applicazione.ServizioImpostazioniAssistenti;
import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.agenti.interno.dominio.Collegamento;
import it.unina.picus.agenti.interno.dominio.DocumentoClient;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.utenze.api.IdentitaAutenticata;

import jakarta.servlet.http.HttpServletResponse;

/**
 * Le due pagine degli assistenti per ogni account: «Assistenti AI», con le azioni da confermare, l'indirizzo da dare
 * all'assistente e quelli collegati, e il consenso, dove l'utente decide se collegare un assistente e con quali
 * permessi.
 */
@Controller
class PagineAssistentiController {

    /** Pagina degli assistenti collegati all'account. */
    static final String PAGINA = "/assistenti";

    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("d MMM uuuu, HH:mm", Locale.ITALIAN)
            .withZone(OraDiRoma.FUSO);
    private static final DateTimeFormatter GIORNO = DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.ITALIAN)
            .withZone(OraDiRoma.FUSO);
    private static final DateTimeFormatter ORA = DateTimeFormatter.ofPattern("HH:mm", Locale.ITALIAN)
            .withZone(OraDiRoma.FUSO);

    private final ServizioCollegamenti collegamenti;
    private final ServizioImpostazioniAssistenti impostazioni;
    private final ServizioClientAssistenti client;
    private final AutorizzazioniAssistenti autorizzazioni;
    private final IndirizziAssistenti indirizzi;
    private final ConfermaAzioni azioni;

    PagineAssistentiController(ServizioCollegamenti collegamenti, ServizioImpostazioniAssistenti impostazioni,
            ServizioClientAssistenti client, AutorizzazioniAssistenti autorizzazioni, IndirizziAssistenti indirizzi,
            ConfermaAzioni azioni) {
        this.collegamenti = collegamenti;
        this.impostazioni = impostazioni;
        this.client = client;
        this.autorizzazioni = autorizzazioni;
        this.indirizzi = indirizzi;
        this.azioni = azioni;
    }

    @GetMapping(PAGINA)
    String collegati(IdentitaAutenticata attore, Model modello) {
        String area = attore.ruolo().name().toLowerCase(Locale.ROOT);
        modello.addAttribute("area", area);
        modello.addAttribute("ritorno", "/" + area + "/dashboard");
        modello.addAttribute("etichettaRitorno", "Area di lavoro");
        modello.addAttribute("attivi", impostazioni.attivi(attore.ruolo()));
        modello.addAttribute("indirizzoMcp", indirizzi.risorsa());
        modello.addAttribute("collegati", collegamenti.miei(attore).stream().map(Collegato::da).toList());
        modello.addAttribute("inAttesa", azioni.inAttesa(attore).stream().map(DaConfermare::da).toList());
        return "assistenti/collegati";
    }

    @GetMapping(ConfigurazioneAssistenti.PAGINA_CONSENSO)
    String consenso(IdentitaAutenticata attore, Principal principale, Model modello, HttpServletResponse risposta,
            @RequestParam(name = "client_id", required = false) String clientId,
            @RequestParam(name = "state", required = false) String stato) {
        modello.addAttribute("ritorno", "/" + attore.ruolo().name().toLowerCase(Locale.ROOT) + "/dashboard");
        Optional<RichiestaInAttesa> richiesta = autorizzazioni.inAttesaDiConsenso(stato, principale.getName())
                .filter(inAttesa -> inAttesa.getClientId().equals(clientId))
                .flatMap(inAttesa -> client.client(clientId).flatMap(documento -> RichiestaInAttesa.da(inAttesa,
                        documento)));
        modello.addAttribute("valida", richiesta.isPresent());
        if (richiesta.isEmpty()) {
            return "assistenti/consenso";
        }
        RichiestaInAttesa trovata = richiesta.get();
        risposta.setHeader(PoliticaConsenso.INTESTAZIONE, PoliticaConsenso.per(trovata.ritorno()));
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

    /**
     * Riga di un'azione da confermare.
     *
     * @param pagina pagina di conferma
     * @param etichetta nome dell'azione
     * @param assistente assistente che l'ha preparata
     * @param preparataIl quando l'ha preparata
     * @param scadeAlle ora oltre la quale non si conferma più
     */
    record DaConfermare(String pagina, String etichetta, String assistente, String preparataIl, String scadeAlle) {

        static DaConfermare da(AzioneInAttesa azione) {
            return new DaConfermare(PagineAzioniController.PAGINA + "/" + azione.id(), azione.etichetta(),
                    azione.assistente(), DATA.format(azione.preparataIl()), ORA.format(azione.scadeIl()));
        }
    }

    /**
     * Riga di un assistente collegato.
     *
     * @param id collegamento
     * @param nome nome dell'assistente
     * @param dominio dominio del suo documento
     * @param permessi permessi concessi
     * @param azioni se può preparare azioni
     * @param collegatoIl data del consenso
     * @param ultimoUso ultima chiamata; {@code null} se non ha ancora chiamato
     * @param scade giorno in cui scade se non lo usa più
     */
    record Collegato(String id, String nome, String dominio, List<String> permessi, boolean azioni,
            String collegatoIl, String ultimoUso, String scade) {

        static Collegato da(Collegamento collegamento) {
            Instant ultimo = collegamento.ultimoUsoIl();
            return new Collegato(collegamento.id(), collegamento.clientNome(), collegamento.clientHost(),
                    collegamento.ambiti().stream().sorted().map(Ambito::descrizione).toList(),
                    collegamento.ambiti().contains(Ambito.AZIONI), DATA.format(collegamento.creatoIl()),
                    ultimo == null ? null : DATA.format(ultimo), GIORNO.format(collegamento.scadeIl()));
        }
    }
}
