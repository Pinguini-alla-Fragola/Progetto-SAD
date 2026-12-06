package it.unina.picus.utenze.web;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Browser senza sessione per i percorsi tra PICUS e la pagina di stato: richieste HTTP vere all'indirizzo esatto
 * (schema, host, porta e percorso), senza cookie e senza proxy di sistema. Segue i reindirizzamenti come un browser,
 * quindi {@code uri()} della risposta è l'indirizzo finale da cui si risolvono gli indirizzi relativi della pagina.
 */
final class VisitatoreHttp {
    private static final Duration ATTESA = Duration.ofSeconds(10);

    private final HttpClient client = HttpClient.newBuilder()
        .proxy(HttpClient.Builder.NO_PROXY)
        .followRedirects(HttpClient.Redirect.NORMAL)
        .connectTimeout(ATTESA)
        .build();

    HttpResponse<String> apri(URI indirizzo) {
        HttpRequest richiesta = HttpRequest.newBuilder(indirizzo)
            .header("Accept", "text/html,application/json,text/css,*/*")
            .timeout(ATTESA)
            .GET()
            .build();
        try {
            return client.send(richiesta, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new UncheckedIOException("Richiesta a " + indirizzo + " non riuscita", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Richiesta a " + indirizzo + " interrotta", e);
        }
    }

    /** Schema, host e porta: dice quale applicazione ha risposto. */
    static String origine(URI indirizzo) {
        return indirizzo.getScheme() + "://" + indirizzo.getHost() + ":" + indirizzo.getPort();
    }
}
