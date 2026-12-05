package it.unina.picus.stato.registro;

import java.net.URI;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configurazione {@code stato}: i componenti monitorati e quanto a lungo un dato pubblicato resta valido.
 *
 * @param componenti elenco dei servizi, nell'ordine in cui compaiono nella pagina
 * @param validita   oltre questo tempo dall'ultima rilevazione la pagina considera i dati scaduti
 * @param urlAccesso indirizzo del link «Accedi a PICUS» nella pagina: un percorso sullo stesso host (come {@code /login})
 *                   oppure l'indirizzo pubblico completo di PICUS quando la pagina sta su un altro host
 */
@ConfigurationProperties("stato")
public record ProprietaStato(List<ComponenteMonitorato> componenti, Duration validita, String urlAccesso) {

    public ProprietaStato {
        if (componenti == null || componenti.isEmpty()) {
            throw new IllegalArgumentException("Serve almeno un componente in stato.componenti");
        }
        Set<String> visti = new HashSet<>();
        for (ComponenteMonitorato componente : componenti) {
            if (!visti.add(componente.id())) {
                throw new IllegalArgumentException("Componente duplicato in stato.componenti: " + componente.id());
            }
        }
        if (validita == null || validita.isNegative() || validita.isZero()) {
            throw new IllegalArgumentException("stato.validita deve essere una durata positiva");
        }
        if (!indirizzoAmmesso(urlAccesso)) {
            throw new IllegalArgumentException("stato.url-accesso deve essere un percorso (/login) o un indirizzo http o https");
        }
        componenti = List.copyOf(componenti);
    }

    private static boolean indirizzoAmmesso(String indirizzo) {
        if (indirizzo == null || indirizzo.isBlank()) {
            return false;
        }
        if (indirizzo.startsWith("/")) {
            return !indirizzo.startsWith("//");
        }
        try {
            URI uri = URI.create(indirizzo);
            return uri.getHost() != null && ("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
