package it.unina.picus.stato.interno.dominio;

import java.net.URI;
import java.util.regex.Pattern;

/**
 * Un servizio di cui si pubblica lo stato. Aggiungerne uno, come Rendicontazione quando diventerà un servizio
 * a parte, vuol dire aggiungere una voce alla configurazione: il codice non cambia.
 *
 * @param id         identificativo stabile usato nei dati pubblici, nelle lettere minuscole, cifre e trattini
 * @param nome       nome mostrato nella pagina
 * @param urlHealth  indirizzo interno da interrogare per sapere se il servizio funziona; non è mai pubblicato
 * @param essenziale se il suo guasto rende inutilizzabile PICUS (interruzione) o ne limita solo una parte
 * @param facoltativo consente di omettere il servizio lasciando vuoto il suo indirizzo
 */
public record ComponenteMonitorato(String id, String nome, URI urlHealth, boolean essenziale, boolean facoltativo) {
    private static final Pattern FORMATO_ID = Pattern.compile("[a-z0-9]++(?:-[a-z0-9]++)*+");

    public ComponenteMonitorato {
        if (id == null || !FORMATO_ID.matcher(id).matches()) {
            throw new IllegalArgumentException("L'id del componente deve avere solo minuscole, cifre e trattini: " + id);
        }
        if (nome == null || nome.isBlank()) {
            throw new IllegalArgumentException("Il componente " + id + " non ha un nome");
        }
        if (facoltativo && (urlHealth == null || urlHealth.toString().isEmpty())) {
            urlHealth = null;
        } else if (urlHealth == null || !(Indirizzi.web(urlHealth) || indirizzoSmtp(urlHealth))) {
            throw new IllegalArgumentException("Il componente " + id
                    + " richiede un indirizzo HTTP o HTTPS con host, oppure smtp://host:porta");
        }
    }

    /** Destinazione SMTP interna nella forma smtp://host:porta, senza credenziali. */
    private static boolean indirizzoSmtp(URI uri) {
        return "smtp".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                && uri.getPort() > 0 && uri.getPort() <= 65535 && uri.getUserInfo() == null
                && uri.getPath().isEmpty() && uri.getQuery() == null && uri.getFragment() == null;
    }
}
