package it.unina.picus.stato;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Visitatore anonimo del servizio di stato: richieste HTTP vere al Tomcat avviato dal test, senza cookie, senza
 * credenziali e senza proxy. Ogni richiesta parte da zero, come un browser che apre la pagina per la prima volta.
 */
final class ClientStato {
    private static final Duration ATTESA = Duration.ofSeconds(10);
    private static final Pattern TAG_LINK = Pattern.compile("<link\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAG_SCRIPT = Pattern.compile("<script\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAG_BODY = Pattern.compile("<body\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAG_A = Pattern.compile("<a\\b[^>]*>", Pattern.CASE_INSENSITIVE);

    private final URI base;
    private final HttpClient senzaRedirect;
    private final HttpClient conRedirect;

    ClientStato(int porta) {
        this.base = URI.create("http://127.0.0.1:" + porta);
        this.senzaRedirect = client(HttpClient.Redirect.NEVER);
        this.conRedirect = client(HttpClient.Redirect.NORMAL);
    }

    private static HttpClient client(HttpClient.Redirect redirect) {
        return HttpClient.newBuilder()
            .proxy(HttpClient.Builder.NO_PROXY)
            .followRedirects(redirect)
            .connectTimeout(ATTESA)
            .build();
    }

    URI indirizzo(String percorso) {
        return base.resolve(percorso);
    }

    /** GET senza seguire i reindirizzamenti. */
    HttpResponse<String> get(String percorso, String... intestazioni) {
        return invia(senzaRedirect, richiesta(indirizzo(percorso), intestazioni).GET().build());
    }

    /** GET che segue i reindirizzamenti come un browser: {@code uri()} della risposta è l'indirizzo finale. */
    HttpResponse<String> apri(String percorso) {
        return apri(indirizzo(percorso));
    }

    HttpResponse<String> apri(URI indirizzo) {
        return invia(conRedirect, richiesta(indirizzo).GET().build());
    }

    /** Richiesta con un metodo qualsiasi e corpo vuoto. */
    HttpResponse<String> invia(String metodo, String percorso, String... intestazioni) {
        return invia(senzaRedirect, richiesta(indirizzo(percorso), intestazioni)
            .method(metodo, HttpRequest.BodyPublishers.noBody()).build());
    }

    private static HttpRequest.Builder richiesta(URI indirizzo, String... intestazioni) {
        HttpRequest.Builder richiesta = HttpRequest.newBuilder(indirizzo).timeout(ATTESA);
        if (intestazioni.length > 0) {
            richiesta.headers(intestazioni);
        }
        return richiesta;
    }

    private static HttpResponse<String> invia(HttpClient client, HttpRequest richiesta) {
        try {
            return client.send(richiesta, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new AssertionError("Il servizio di stato non risponde a " + richiesta.uri(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Richiesta interrotta: " + richiesta.uri(), e);
        }
    }

    /** Fogli di stile, script e file dei dati che la pagina carica, come scritti nell'HTML. */
    static List<String> risorseDellaPagina(String html) {
        List<String> risorse = new ArrayList<>();
        for (String tag : tag(TAG_LINK, html)) {
            if (attributo(tag, "rel").filter("stylesheet"::equalsIgnoreCase).isPresent()) {
                attributo(tag, "href").ifPresent(risorse::add);
            }
        }
        for (String tag : tag(TAG_SCRIPT, html)) {
            attributo(tag, "src").ifPresent(risorse::add);
        }
        sorgenteDati(html).ifPresent(risorse::add);
        return risorse;
    }

    /** File dei dati indicato da {@code data-sorgente} sul {@code <body>}. */
    static Optional<String> sorgenteDati(String html) {
        return tag(TAG_BODY, html).stream().findFirst().flatMap(body -> attributo(body, "data-sorgente"));
    }

    /** Indirizzo di accesso a PICUS indicato da {@code data-accesso} sul {@code <body>}. */
    static Optional<String> accessoDichiarato(String html) {
        return tag(TAG_BODY, html).stream().findFirst().flatMap(body -> attributo(body, "data-accesso"));
    }

    /** {@code href} dei link marcati {@code data-link-accesso}. */
    static List<String> linkDiAccesso(String html) {
        return tag(TAG_A, html).stream()
            .filter(tag -> Pattern.compile("\\sdata-link-accesso[\\s>=]").matcher(tag).find())
            .map(tag -> attributo(tag, "href").orElse(""))
            .toList();
    }

    private static List<String> tag(Pattern tipo, String html) {
        List<String> trovati = new ArrayList<>();
        Matcher tag = tipo.matcher(html);
        while (tag.find()) {
            trovati.add(tag.group());
        }
        return trovati;
    }

    private static Optional<String> attributo(String tag, String nome) {
        Matcher valore = Pattern.compile("\\s" + Pattern.quote(nome) + "\\s*=\\s*\"([^\"]*)\"",
            Pattern.CASE_INSENSITIVE).matcher(tag);
        return valore.find() ? Optional.of(valore.group(1)) : Optional.empty();
    }
}
