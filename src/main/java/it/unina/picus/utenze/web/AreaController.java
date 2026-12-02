package it.unina.picus.utenze.web;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;

import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import it.unina.picus.catalogo.api.CatalogoApi.Comune;
import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.api.UtenzeApi.AccountAmministrativo;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;

/** Adattatore MVC per il login e le aree riservate dei tre ruoli. */
@Controller
class AreaController {

    private final UtenzeApi utenze;
    private final ConsultazioneCatalogoApi catalogo;
    private final Environment ambiente;

    AreaController(UtenzeApi utenze, ConsultazioneCatalogoApi catalogo, Environment ambiente) {
        this.utenze = utenze;
        this.catalogo = catalogo;
        this.ambiente = ambiente;
    }

    @GetMapping("/login")
    String login(@AuthenticationPrincipal PrincipalePicus principale, Model modello) {
        if (principale != null) {
            return "redirect:/";
        }
        boolean skeleton = ambiente.acceptsProfiles(Profiles.of("skeleton"));
        modello.addAttribute("skeleton", skeleton);
        boolean demo = ambiente.acceptsProfiles(Profiles.of("demo"));
        modello.addAttribute("demo", skeleton || demo);
        if (demo) {
            modello.addAttribute("passwordDemo", ambiente.getProperty("PICUS_DEMO_PASSWORD"));
        }
        modello.addAttribute("emailOptDemo", skeleton ? "opt@picus.test" : "opt-a@picus.test");
        return "login";
    }

    @GetMapping({"/", "/dashboard"})
    String home(IdentitaAutenticata identita) {
        return "redirect:/" + vistaArea(identita.ruolo());
    }

    @GetMapping({"/banco/dashboard", "/opt/dashboard", "/operatore/dashboard"})
    String dashboard(IdentitaAutenticata identita, Model modello) {
        var account = utenze.cercaAccount(identita.accountId())
                .orElseThrow(() -> new AccessDeniedException("Account non disponibile"));
        modello.addAttribute("utente", account);
        boolean skeleton = ambiente.acceptsProfiles(Profiles.of("skeleton"));
        modello.addAttribute("skeleton", skeleton);

        if (identita.ruolo() == RuoloUtente.BANCO) {
            var comuni = skeleton ? List.<Comune>of() : catalogo.elencoComuni();
            modello.addAttribute("comuni", comuni);
            modello.addAttribute("nomiComuni", comuni.stream()
                    .collect(Collectors.toMap(Comune::codice, Comune::nome)));
            aggiungiElencoAccount(modello);
        } else if (identita.ruolo() == RuoloUtente.OPT) {
            utenze.consultaPropriaOpt(identita).ifPresent(profilo -> {
                modello.addAttribute("profiloOpt", profilo);
                modello.addAttribute("comuneProfiloOpt", catalogo.cercaComune(profilo.comuneCodice())
                        .map(Comune::etichettaCompleta).orElse(profilo.comuneCodice()));
            });
        }
        return vistaArea(identita.ruolo());
    }

    /**
     * Restituisce soltanto l'elenco account del Banco, cosi' il refresh dopo revoche e reinvii
     * non ricarica l'intera dashboard ne' l'elenco completo dei comuni.
     */
    @GetMapping("/banco/dashboard/account")
    String elencoAccount(Model modello) {
        var elenco = aggiungiElencoAccount(modello);
        var codici = elenco.stream().map(AccountAmministrativo::comuneCodice)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        modello.addAttribute("nomiComuni", catalogo.cercaComuni(codici).values().stream()
                .collect(Collectors.toMap(Comune::codice, Comune::nome, (a, b) -> a)));
        return "banco/dashboard :: elencoAccount";
    }

    private List<AccountAmministrativo> aggiungiElencoAccount(Model modello) {
        var opt = utenze.elencoAccountPerRuolo(RuoloUtente.OPT);
        var operatori = utenze.elencoAccountPerRuolo(RuoloUtente.OPERATORE);
        var elenco = new ArrayList<AccountAmministrativo>(opt.size() + operatori.size());
        elenco.addAll(opt);
        elenco.addAll(operatori);
        modello.addAttribute("optElenco", opt);
        modello.addAttribute("accountElenco", elenco);
        return elenco;
    }

    private static String vistaArea(RuoloUtente ruolo) {
        return ruolo.name().toLowerCase(Locale.ROOT) + "/dashboard";
    }
}
