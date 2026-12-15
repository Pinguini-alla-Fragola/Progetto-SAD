package it.unina.picus.agenti.interno.dominio;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Client di un assistente come lo descrive il documento pubblicato al suo {@code client_id} (Client ID Metadata
 * Document, la registrazione dei client prevista da MCP). PICUS accetta solo client pubblici, senza segreto, che usano il
 * codice di autorizzazione con PKCE.
 *
 * @param clientId indirizzo del documento, che è anche l'identificativo del client
 * @param nome nome da mostrare a chi dà il consenso; senza nome nel documento, l'host del client
 * @param redirectUris indirizzi a cui il client riceve il codice di autorizzazione
 * @param originiCompletamento origini HTTPS a cui l'assistente rimanda il browser dopo il ritorno, per completare il
 *        collegamento; le dichiara solo un documento custodito da PICUS, mai uno letto dalla rete
 */
public record DocumentoClient(URI clientId, String nome, List<String> redirectUris,
        List<String> originiCompletamento) {

    /** Lunghezza massima del nome mostrato nel consenso. */
    public static final int NOME_MASSIMO = 80;
    private static final int REDIRECT_MASSIMI = 10;
    private static final int REDIRECT_LUNGHEZZA_MASSIMA = 512;
    private static final Set<String> HOST_LOCALI = Set.of("localhost", "127.0.0.1", "[::1]");
    /** Schema privato di un'app installata (RFC 8252, 7.1): un nome di dominio rovesciato, con almeno un punto. */
    private static final Pattern SCHEMA_PRIVATO = Pattern.compile("[a-z][a-z0-9+-]*+(?:\\.[a-z0-9+-]++)++");
    private static final Pattern CONTROLLO = Pattern.compile("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]");

    public DocumentoClient {
        redirectUris = List.copyOf(redirectUris);
        originiCompletamento = List.copyOf(originiCompletamento);
    }

    /**
     * Client senza origini di completamento, come tutti quelli letti dalla rete.
     *
     * @param clientId indirizzo del documento
     * @param nome nome da mostrare a chi dà il consenso
     * @param redirectUris indirizzi a cui il client riceve il codice di autorizzazione
     */
    public DocumentoClient(URI clientId, String nome, List<String> redirectUris) {
        this(clientId, nome, redirectUris, List.of());
    }

    /**
     * Lo stesso client con le origini a cui rimanda il browser dopo il ritorno.
     *
     * @param valore elenco di origini HTTPS, solo schema, host ed eventuale porta; {@code null} se non ce ne sono
     * @return il client con le origini
     * @throws DocumentoClientNonValidoException se l'elenco non è fatto di origini HTTPS
     */
    public DocumentoClient conOriginiCompletamento(Object valore) {
        if (valore == null) {
            return this;
        }
        if (!(valore instanceof List<?> elenco) || elenco.size() > REDIRECT_MASSIMI) {
            throw new DocumentoClientNonValidoException("origini di completamento non valide");
        }
        List<String> origini = new ArrayList<>();
        for (Object voce : elenco) {
            origini.add(origineHttps(voce));
        }
        return new DocumentoClient(clientId, nome, redirectUris, origini);
    }

    /**
     * Legge e controlla il documento del client.
     *
     * @param indirizzo indirizzo da cui è stato letto, cioè il {@code client_id} chiesto
     * @param json contenuto del documento
     * @return il client descritto
     * @throws DocumentoClientNonValidoException se il documento non descrive un client pubblico utilizzabile
     */
    public static DocumentoClient leggi(URI indirizzo, Map<String, Object> json) {
        if (!(json.get("client_id") instanceof String dichiarato) || !dichiarato.equals(indirizzo.toString())) {
            throw new DocumentoClientNonValidoException("client_id diverso dall'indirizzo del documento");
        }
        if (json.containsKey("client_secret") || json.containsKey("client_secret_expires_at")) {
            throw new DocumentoClientNonValidoException("il documento contiene un segreto");
        }
        Object metodo = json.get("token_endpoint_auth_method");
        if (metodo != null && !"none".equals(metodo)) {
            throw new DocumentoClientNonValidoException("solo client pubblici (token_endpoint_auth_method none)");
        }
        richiedeValore(json, "grant_types", "authorization_code");
        richiedeValore(json, "response_types", "code");
        List<String> redirect = redirect(json.get("redirect_uris"));
        return new DocumentoClient(indirizzo, nome(json.get("client_name"), indirizzo), redirect);
    }

    /**
     * Se il client può ricevere il codice a questo indirizzo: uno di quelli del documento, identico; per un indirizzo
     * di loopback in HTTP la porta può cambiare, come prevede RFC 8252 per le app installate.
     *
     * @param richiesto indirizzo della richiesta di autorizzazione
     * @return vero se ammesso
     */
    public boolean ammetteRedirect(String richiesto) {
        return corrisponde(redirectUris, richiesto);
    }

    /**
     * Se un indirizzo di ritorno corrisponde a uno di quelli registrati: identico, oppure di loopback in HTTP con lo
     * stesso host, percorso e query e una porta qualsiasi.
     *
     * @param registrati indirizzi del documento del client
     * @param richiesto indirizzo della richiesta di autorizzazione
     * @return vero se ammesso
     */
    public static boolean corrisponde(Collection<String> registrati, String richiesto) {
        if (richiesto == null) {
            return false;
        }
        if (registrati.contains(richiesto)) {
            return true;
        }
        URI uri = uri(richiesto);
        if (uri == null || !loopback(uri) || uri.getRawFragment() != null || uri.getRawUserInfo() != null) {
            return false;
        }
        return registrati.stream().map(DocumentoClient::uri)
                .anyMatch(registrato -> registrato != null && loopback(registrato)
                        && registrato.getHost().equalsIgnoreCase(uri.getHost())
                        && registrato.getRawPath().equals(uri.getRawPath())
                        && Objects.equals(registrato.getRawQuery(), uri.getRawQuery()));
    }

    /** {@return host del client, da mostrare accanto al nome} */
    public String host() {
        return clientId.getHost().toLowerCase(Locale.ROOT);
    }

    private static void richiedeValore(Map<String, Object> json, String campo, String valore) {
        Object elenco = json.get(campo);
        if (elenco != null && !(elenco instanceof List<?> valori && valori.contains(valore))) {
            throw new DocumentoClientNonValidoException(campo + " senza " + valore);
        }
    }

    private static List<String> redirect(Object valore) {
        if (!(valore instanceof List<?> elenco) || elenco.isEmpty() || elenco.size() > REDIRECT_MASSIMI) {
            throw new DocumentoClientNonValidoException("redirect_uris mancanti o troppi");
        }
        List<String> redirect = new ArrayList<>();
        for (Object voce : elenco) {
            if (!(voce instanceof String indirizzo) || indirizzo.length() > REDIRECT_LUNGHEZZA_MASSIMA
                    || !redirectAmmesso(indirizzo)) {
                throw new DocumentoClientNonValidoException("redirect_uri non ammesso");
            }
            redirect.add(indirizzo);
        }
        return redirect;
    }

    private static String origineHttps(Object voce) {
        URI uri = voce instanceof String testo ? uri(testo) : null;
        boolean origine = uri != null && "https".equals(uri.getScheme()) && uri.getHost() != null
                && uri.getRawUserInfo() == null && uri.getRawPath().isEmpty() && uri.getRawQuery() == null
                && uri.getRawFragment() == null;
        if (!origine) {
            throw new DocumentoClientNonValidoException("origine di completamento non HTTPS");
        }
        return uri.toString().toLowerCase(Locale.ROOT);
    }

    private static boolean redirectAmmesso(String indirizzo) {
        URI uri = uri(indirizzo);
        if (uri == null || !uri.isAbsolute() || uri.getRawFragment() != null || uri.getRawUserInfo() != null) {
            return false;
        }
        String schema = uri.getScheme().toLowerCase(Locale.ROOT);
        return switch (schema) {
            case "https" -> uri.getHost() != null;
            case "http" -> loopback(uri);
            default -> SCHEMA_PRIVATO.matcher(schema).matches();
        };
    }

    private static boolean loopback(URI uri) {
        return "http".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                && HOST_LOCALI.contains(uri.getHost().toLowerCase(Locale.ROOT)) && uri.getRawPath() != null;
    }

    private static String nome(Object valore, URI indirizzo) {
        if (valore instanceof String scritto) {
            String pulito = CONTROLLO.matcher(scritto).replaceAll("").strip();
            if (!pulito.isEmpty()) {
                return pulito.length() > NOME_MASSIMO ? pulito.substring(0, NOME_MASSIMO) : pulito;
            }
        }
        return indirizzo.getHost();
    }

    private static URI uri(String testo) {
        try {
            return new URI(testo);
        } catch (URISyntaxException e) {
            return null;
        }
    }
}
