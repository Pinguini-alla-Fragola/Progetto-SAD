package it.unina.picus.agenti.web;

import java.net.URI;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Content Security Policy della pagina di consenso. È quella di tutte le pagine, con una differenza: il modulo del
 * consenso va a {@code /oauth2/authorize}, che risponde con un redirect all'assistente, e i browser applicano
 * {@code form-action} anche a quel redirect e a quelli che seguono. Per questo la pagina ammette, oltre a PICUS, solo
 * l'origine a cui torna la richiesta in attesa e le origini di completamento che PICUS conosce per quel client (Muse
 * passa da {@code agent.meta.ai} a {@code muse.ai}).
 */
final class PoliticaConsenso {

    /** Intestazione della politica, scritta dalla pagina prima che Spring Security metta quella comune. */
    static final String INTESTAZIONE = "Content-Security-Policy";

    private static final Set<String> SCHEMI_WEB = Set.of("http", "https");

    private PoliticaConsenso() {
    }

    /**
     * Politica della pagina per una richiesta che torna a questo indirizzo.
     *
     * @param ritorno {@code redirect_uri} della richiesta in attesa, già confrontato con il documento del client
     * @param completamento origini HTTPS a cui il client rimanda il browser dopo il ritorno, dal suo documento
     * @return le direttive della politica
     */
    static String per(String ritorno, List<String> completamento) {
        var moduli = new LinkedHashSet<String>();
        moduli.add("'self'");
        moduli.add(destinazione(URI.create(ritorno)));
        moduli.addAll(completamento);
        return String.join("; ",
                "default-src 'self'",
                "img-src 'self' data:",
                "object-src 'none'",
                "base-uri 'self'",
                "form-action " + String.join(" ", moduli),
                "frame-ancestors 'none'");
    }

    /**
     * Origine dell'indirizzo di ritorno come sorgente CSP: schema, host e porta per http e https; solo lo schema per
     * gli schemi privati delle app e per gli host IPv6, che le sorgenti CSP non sanno scrivere.
     */
    private static String destinazione(URI ritorno) {
        String schema = ritorno.getScheme().toLowerCase(Locale.ROOT);
        String host = ritorno.getHost();
        if (!SCHEMI_WEB.contains(schema) || host == null || host.startsWith("[")) {
            return schema + ":";
        }
        String porta = ritorno.getPort() < 0 ? "" : ":" + ritorno.getPort();
        return schema + "://" + host.toLowerCase(Locale.ROOT) + porta;
    }
}
