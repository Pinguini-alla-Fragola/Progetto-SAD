package it.unina.picus.stato.interno.dominio;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

/** Regole comuni sugli indirizzi configurati: lo schema si confronta senza distinguere maiuscole e minuscole. */
public final class Indirizzi {
    private static final Set<String> SCHEMI_WEB = Set.of("http", "https");

    private Indirizzi() {
    }

    /** Indirizzo assoluto http o https con un host. */
    public static boolean web(URI uri) {
        return uri.getHost() != null && uri.getScheme() != null
                && SCHEMI_WEB.contains(uri.getScheme().toLowerCase(Locale.ROOT));
    }

    /** Percorso sullo stesso host ({@code /login}) oppure indirizzo web assoluto. */
    public static boolean percorsoOWeb(String indirizzo) {
        if (indirizzo.startsWith("//")) {
            // «//host» e «///host» portano a un altro host, anche se URI non vi riconosce un'autorità.
            return false;
        }
        try {
            // URI rifiuta il backslash, le tabulazioni, gli a capo e gli spazi: i browser li tolgono o li leggono come «/».
            URI uri = URI.create(indirizzo);
            return indirizzo.startsWith("/") || web(uri);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
