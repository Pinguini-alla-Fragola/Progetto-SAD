package it.unina.picus.utenze.interno.integrazioni;

import java.time.Duration;
import java.util.List;

import it.unina.picus.shared.ModelloEmailLink;
import it.unina.picus.shared.ModelloEmailLink.Contenuto;
import it.unina.picus.shared.ModelloEmailLink.Dato;
import it.unina.picus.shared.ModelloEmailLink.Introduzione;
import it.unina.picus.shared.ModelloEmailLink.Testi;

/** Testi delle email di utenze, impaginati con {@link ModelloEmailLink}. */
final class ModelloEmailUtenze {

    private ModelloEmailUtenze() {
    }

    /**
     * Email con il link per attivare l'account appena creato dal Banco e scegliere la password.
     *
     * @param nome nome dell'organizzazione o della persona, se noto
     * @param email indirizzo dell'account
     * @param link indirizzo completo del link
     * @param validita durata del link, dalla configurazione degli accessi
     */
    static Contenuto attivazione(String nome, String email, String link, Duration validita) {
        String durata = ModelloEmailLink.inParole(validita);
        String seguito = " Scegli una password per entrare la prima volta.";
        Introduzione introduzione = nome == null || nome.isBlank()
                ? Introduzione.semplice("Il tuo account PICUS è pronto." + seguito)
                : new Introduzione("L’account PICUS di ", nome.trim(), " è pronto." + seguito);
        Testi testi = new Testi("Attiva il tuo account PICUS",
                "Scegli la password per entrare la prima volta. Il link vale " + durata + ".",
                "Attiva il tuo account", "Scegli la password",
                List.of("Il link vale " + durata + " e una sola volta. Se è scaduto, aprilo lo stesso: dalla pagina ne "
                                + "chiedi uno nuovo.",
                        "Non aspettavi questa email? Puoi ignorarla: senza password l’account non si attiva."));
        return ModelloEmailLink.componi(testi, introduzione, List.of(new Dato("Email dell’account", email)), link);
    }

    /**
     * Email con il link per scegliere una nuova password.
     *
     * @param email indirizzo dell'account
     * @param link indirizzo completo del link
     * @param validita durata del link ({@code RecuperoPasswordService.DURATA_VALIDITA})
     */
    static Contenuto recuperoPassword(String email, String link, Duration validita) {
        String durata = ModelloEmailLink.inParole(validita);
        Testi testi = new Testi("Nuova password per PICUS", "Il link vale " + durata + " e una sola volta.",
                "Scegli una nuova password", "Scegli la nuova password",
                List.of("Il link vale " + durata + " e una sola volta. Se è scaduto, chiedine un altro dalla pagina di "
                                + "accesso.",
                        "Non l’hai chiesto tu? Ignora questa email: la password resta quella di adesso."));
        return ModelloEmailLink.componi(testi,
                Introduzione.semplice("Hai chiesto di cambiare la password del tuo account PICUS."),
                List.of(new Dato("Email dell’account", email)), link);
    }
}
