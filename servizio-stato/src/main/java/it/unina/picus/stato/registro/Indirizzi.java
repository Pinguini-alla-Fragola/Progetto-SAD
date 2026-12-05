package it.unina.picus.stato.registro;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

/** Regole comuni sugli indirizzi configurati: lo schema si confronta senza distinguere maiuscole e minuscole. */
final class Indirizzi {
    private static final Set<String> SCHEMI_WEB = Set.of("http", "https");

    private Indirizzi() {
    }

    /** Indirizzo assoluto http o https con un host. */
    static boolean web(URI uri) {
        return uri.getHost() != null && uri.getScheme() != null
                && SCHEMI_WEB.contains(uri.getScheme().toLowerCase(Locale.ROOT));
    }

    /** Percorso sullo stesso host ({@code /login}) oppure indirizzo web assoluto. */
    static boolean percorsoOWeb(String indirizzo) {
        if (indirizzo.startsWith("/")) {
            // «//host» e «/\host» sono letti dai browser come un altro host.
            return !indirizzo.startsWith("//") && indirizzo.indexOf('\\') < 0;
        }
        try {
            return web(URI.create(indirizzo));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
