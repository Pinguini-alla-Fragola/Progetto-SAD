package it.unina.picus.agenti.web;

import java.net.URI;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * Content Security Policy della pagina di consenso. È quella di tutte le pagine, con una differenza: il modulo del
 * consenso va a {@code /oauth2/authorize}, che risponde con un redirect all'assistente, e Chrome applica
 * {@code form-action} a tutta la catena di redirect. Dopo il ritorno l'assistente può rimandare altrove (Muse passa da
 * {@code agent.meta.ai} a un altro sito di Meta), e la politica non può conoscere quei passi: la pagina ammette PICUS,
 * qualunque origine HTTPS e, se il ritorno non è HTTPS, la sua destinazione (loopback o schema privato di un'app).
 */
final class PoliticaConsenso {

    /** Intestazione della politica, scritta dalla pagina prima che Spring Security metta quella comune. */
    static final String INTESTAZIONE = "Content-Security-Policy";

    private PoliticaConsenso() {
    }

    /**
     * Politica della pagina per una richiesta che torna a questo indirizzo.
     *
     * @param ritorno {@code redirect_uri} della richiesta in attesa, già confrontato con il documento del client
     * @return le direttive della politica
     */
    static String per(String ritorno) {
        var moduli = new LinkedHashSet<>(List.of("'self'", "https:", destinazione(URI.create(ritorno))));
        return String.join("; ",
                "default-src 'self'",
                "img-src 'self' data:",
                "object-src 'none'",
                "base-uri 'self'",
                "form-action " + String.join(" ", moduli),
                "frame-ancestors 'none'");
    }

    /**
     * Indirizzo di ritorno come sorgente CSP: schema, host e porta per il loopback in http; solo lo schema per HTTPS,
     * per gli schemi privati delle app e per gli host IPv6, che le sorgenti CSP non sanno scrivere.
     */
    private static String destinazione(URI ritorno) {
        String schema = ritorno.getScheme().toLowerCase(Locale.ROOT);
        String host = ritorno.getHost();
        if (!"http".equals(schema) || host == null || host.startsWith("[")) {
            return schema + ":";
        }
        String porta = ritorno.getPort() < 0 ? "" : ":" + ritorno.getPort();
        return schema + "://" + host.toLowerCase(Locale.ROOT) + porta;
    }
}
