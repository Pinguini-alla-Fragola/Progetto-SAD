package it.unina.picus.utenze.web;

import java.io.Serial;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.shared.ParametriElenco;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze.AccountAmministrativo;
import it.unina.picus.utenze.interno.applicazione.ElencoAccountBanco;
import it.unina.picus.utenze.interno.applicazione.ElencoAccountBanco.RicercaAccount;

/**
 * Espone al Banco l'elenco aggiornato di OPT o Operatori senza ricaricare la pagina,
 * omettendo recapiti email e altri dati personali superflui per le consultazioni.
 */
@RestController
@RequestMapping(value = "/api/utenze/rubrica", produces = MediaType.APPLICATION_JSON_VALUE)
class RubricaBancoController {

    private static final String MESSAGGIO_RUOLO = "Indica un ruolo valido (OPT o OPERATORE)";

    private final ElencoAccountBanco elenco;

    RubricaBancoController(ElencoAccountBanco elenco) {
        this.elenco = elenco;
    }

    /**
     * Restituisce una pagina degli account del ruolo richiesto ({@code OPT} o {@code OPERATORE}) in qualsiasi stato,
     * inclusi gli account revocati o in attesa, ordinati per nome. Chi usa la rubrica per risolvere i nomi ne legge
     * tutte le pagine; ricerca e filtro per stato valgono su tutto l'elenco.
     *
     * @param attore identità verificata del Banco di coordinamento
     * @param ruolo ruolo da consultare ({@code OPT} o {@code OPERATORE})
     * @param testo parole cercate in nome, codice struttura, tipologia, email, comune, referente, ruolo e stato;
     *              facoltativo
     * @param stato stato degli account; facoltativo
     * @param pagina numero della pagina, da zero; facoltativo
     * @param dimensione voci per pagina, da 1 a 100; facoltativo
     * @return pagina di voci di rubrica prive di recapiti email
     */
    @GetMapping
    public Pagina<VoceRubricaJson> elenca(IdentitaAutenticata attore, @RequestParam String ruolo,
            @RequestParam(required = false) String testo, @RequestParam(required = false) String stato,
            @RequestParam(required = false) String pagina, @RequestParam(required = false) String dimensione) {
        RuoloUtente target = switch (ruolo.strip().toUpperCase(Locale.ROOT)) {
            case "OPT" -> RuoloUtente.OPT;
            case "OPERATORE" -> RuoloUtente.OPERATORE;
            default -> throw new RuoloRubricaNonValidoException();
        };
        ParametriElenco parametri = new ParametriElenco();
        String cercato = parametri.testo(testo);
        StatoUtenza filtroStato = parametri.scelta("stato", stato, ParametriAccount.STATI);
        Paginazione paginazione = parametri.paginazione(pagina, dimensione);
        parametri.verifica();
        Pagina<AccountAmministrativo> letta = elenco.cerca(attore,
                new RicercaAccount(cercato, target, filtroStato, paginazione));
        Set<UUID> omonimi = elenco.omonimi(attore, letta.elementi().stream().map(AccountAmministrativo::id)
                .collect(Collectors.toSet()));
        return letta.map(account -> VoceRubricaJson.da(account, omonimi.contains(account.id())));
    }

    @ExceptionHandler(RuoloRubricaNonValidoException.class)
    ResponseEntity<ErroreApi> ruoloNonValido() {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, MESSAGGIO_RUOLO, Map.of("ruolo", MESSAGGIO_RUOLO));
    }

    private static final class RuoloRubricaNonValidoException extends RuntimeException {
        @Serial
        private static final long serialVersionUID = 1L;
    }

    /**
     * Voce minima di rubrica per identificare OPT o Operatori e distinguere gli omonimi.
     *
     * @param id identificativo stabile dell'account
     * @param nome denominazione visualizzata
     * @param riferimento codice struttura per OPT o tipologia per Operatore
     * @param stato stato corrente dell'account
     * @param referente nome e cognome della persona che il Banco contatta per l'OPT, {@code null} se non indicato
     *                  o per un operatore
     * @param omonimo {@code true} se un altro account dello stesso ruolo ha lo stesso nome, in qualsiasi pagina
     */
    record VoceRubricaJson(UUID id, String nome, String riferimento, String stato, String referente,
            boolean omonimo) {
        static VoceRubricaJson da(AccountAmministrativo account, boolean omonimo) {
            String referente = account.referente() == null ? null : account.referente().nomeCompleto();
            return new VoceRubricaJson(account.id(), account.nomeVisualizzato(), account.riferimento(),
                    account.stato().name(), referente, omonimo);
        }
    }
}
