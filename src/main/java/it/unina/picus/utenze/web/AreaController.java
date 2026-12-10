package it.unina.picus.utenze.web;

import java.util.Locale;

import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RiferimentiCatalogo;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze;
import it.unina.picus.utenze.interno.applicazione.ProfiliOperatore;

import jakarta.servlet.http.HttpServletRequest;

/** Adattatore MVC per il login e le aree riservate dei tre ruoli. */
@Controller
class AreaController {

    private final UtenzeApi utenze;
    private final AmministrazioneUtenze amministrazione;
    private final RiferimentiCatalogo catalogo;
    private final Environment ambiente;
    private final SbloccoImpostazioniBanco sbloccoImpostazioni;
    private final LinkStatoServizi linkStatoServizi;
    private final ProfiliOperatore profiliOperatore;

    AreaController(UtenzeApi utenze, AmministrazioneUtenze amministrazione, RiferimentiCatalogo catalogo, Environment ambiente, SbloccoImpostazioniBanco sbloccoImpostazioni,
            LinkStatoServizi linkStatoServizi, ProfiliOperatore profiliOperatore) {
        this.utenze = utenze;
        this.amministrazione = amministrazione;
        this.catalogo = catalogo;
        this.ambiente = ambiente;
        this.sbloccoImpostazioni = sbloccoImpostazioni;
        this.linkStatoServizi = linkStatoServizi;
        this.profiliOperatore = profiliOperatore;
    }

    @GetMapping("/login")
    String login(@AuthenticationPrincipal PrincipalePicus principale, Model modello) {
        if (principale != null) {
            return "redirect:/";
        }
        boolean demo = ambiente.acceptsProfiles(Profiles.of("demo"));
        modello.addAttribute("demo", demo);
        if (demo) {
            modello.addAttribute("passwordDemo", ambiente.getProperty("PICUS_DEMO_PASSWORD"));
        }
        modello.addAttribute("urlStatoServizi", linkStatoServizi.indirizzo());
        return "login";
    }

    @GetMapping({"/", "/dashboard"})
    String home(IdentitaAutenticata identita) {
        return "redirect:/" + vistaArea(identita.ruolo());
    }

    @GetMapping({"/banco/dashboard", "/opt/dashboard", "/operatore/dashboard"})
    String dashboard(IdentitaAutenticata identita, Model modello, HttpServletRequest richiesta) {
        var account = utenze.cercaAccount(identita.accountId())
                .orElseThrow(() -> new AccessDeniedException("Account non disponibile"));
        modello.addAttribute("utente", account);

        if (identita.ruolo() == RuoloUtente.BANCO) {
            modello.addAttribute("comuni", catalogo.comuniSelezionabili());
            modello.addAttribute("sbloccoImpostazioni", sbloccoImpostazioni.stato(richiesta));
        } else if (identita.ruolo() == RuoloUtente.OPT) {
            amministrazione.consultaPropriaOpt(identita).ifPresent(profilo -> {
                modello.addAttribute("profiloOpt", profilo);
                modello.addAttribute("comuneProfiloOpt",
                        catalogo.etichettaComune(profilo.comuneCodice()).orElse(profilo.comuneCodice()));
            });
        } else if (identita.ruolo() == RuoloUtente.OPERATORE) {
            modello.addAttribute("profiloOperatore", profiliOperatore.consulta(identita));
            modello.addAttribute("comuni", catalogo.comuniSelezionabili());
        }
        return vistaArea(identita.ruolo());
    }

    private static String vistaArea(RuoloUtente ruolo) {
        return ruolo.name().toLowerCase(Locale.ROOT) + "/dashboard";
    }
}
