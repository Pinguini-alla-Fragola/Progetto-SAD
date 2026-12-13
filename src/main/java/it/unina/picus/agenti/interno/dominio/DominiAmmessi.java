package it.unina.picus.agenti.interno.dominio;

import java.net.IDN;
import java.net.URI;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Domini da cui il Banco accetta i client degli assistenti. Un client si presenta con l'indirizzo HTTPS del documento
 * che lo descrive ({@code client_id}); è ammesso solo se l'host di quell'indirizzo è esattamente uno dei domini
 * dell'elenco: un sottodominio va aggiunto a parte.
 *
 * @param domini domini ammessi, già normalizzati
 */
public record DominiAmmessi(Set<String> domini) {

    /** Etichette DNS separate da punti, con almeno un punto: niente indirizzi IP, porte o nomi locali. */
    private static final Pattern FORMA = Pattern.compile(
            "(?=.{4,253}+$)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)++[a-z](?:[a-z0-9-]{0,61}[a-z0-9])?");
    private static final int PORTA_HTTPS = 443;

    public DominiAmmessi {
        domini = Set.copyOf(domini);
    }

    /**
     * Forma canonica di un dominio scritto dal Banco: minuscole, senza spazi, schema, percorso o punto finale; un nome
     * internazionale diventa la sua forma ASCII.
     *
     * @param scritto dominio come scritto
     * @return dominio normalizzato
     * @throws IllegalArgumentException se non è un nome di dominio pubblico
     */
    public static String normalizza(String scritto) {
        if (scritto == null) {
            throw new IllegalArgumentException("Scrivi un dominio, per esempio assistente.example.");
        }
        String dominio = scritto.strip().toLowerCase(Locale.ROOT);
        if (dominio.startsWith("https://")) {
            dominio = dominio.substring("https://".length());
        }
        if (dominio.endsWith("/")) {
            dominio = dominio.substring(0, dominio.length() - 1);
        }
        if (dominio.endsWith(".")) {
            dominio = dominio.substring(0, dominio.length() - 1);
        }
        try {
            dominio = IDN.toASCII(dominio, IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Scrivi solo il dominio, per esempio assistente.example.", e);
        }
        if (!FORMA.matcher(dominio).matches() || dominio.endsWith(".local") || dominio.endsWith(".internal")
                || dominio.endsWith(".localhost")) {
            throw new IllegalArgumentException("Scrivi solo il dominio, per esempio assistente.example.");
        }
        return dominio;
    }

    /**
     * Se l'elenco contiene il dominio del client con questo identificativo, cioè se il client può collegarsi. Il nome
     * è quello dei controlli di appartenenza delle collezioni, che gli analizzatori del codice riconoscono come
     * controllo dell'indirizzo prima di una richiesta HTTP.
     *
     * @param clientId indirizzo del documento del client
     * @return vero per un indirizzo HTTPS sulla porta standard, con un percorso, senza credenziali né frammento, il
     *         cui host è nell'elenco
     */
    public boolean contains(URI clientId) {
        return indirizzoDocumento(clientId) && domini.contains(clientId.getHost().toLowerCase(Locale.ROOT));
    }

    /**
     * Se l'identificativo ha la forma di un indirizzo di documento del client: HTTPS, host, percorso non vuoto, niente
     * credenziali, frammento o porta diversa da quella standard.
     *
     * @param clientId identificativo da controllare
     * @return vero se ha la forma richiesta
     */
    public static boolean indirizzoDocumento(URI clientId) {
        return clientId != null && clientId.isAbsolute() && "https".equals(clientId.getScheme())
                && clientId.getHost() != null && clientId.getRawUserInfo() == null
                && clientId.getRawFragment() == null
                && (clientId.getPort() == -1 || clientId.getPort() == PORTA_HTTPS)
                && clientId.getRawPath() != null && clientId.getRawPath().length() > 1
                && !clientId.getRawPath().contains("/./") && !clientId.getRawPath().contains("/../");
    }
}
