package it.unina.picus.stato.interno.applicazione;

import java.nio.file.Path;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.boot.context.properties.ConfigurationProperties;

import it.unina.picus.stato.interno.dominio.ComponenteMonitorato;
import it.unina.picus.stato.interno.dominio.Indirizzi;

/**
 * Configurazione {@code stato}: i componenti monitorati e quanto a lungo un dato pubblicato resta valido.
 *
 * @param componenti elenco dei servizi, nell'ordine in cui compaiono nella pagina
 * @param validita   oltre questo tempo dall'ultima rilevazione la pagina considera i dati scaduti
 * @param urlAccesso indirizzo del link «Accedi a PICUS» nella pagina: un percorso sullo stesso host (come {@code /login})
 *                   oppure l'indirizzo pubblico completo di PICUS quando la pagina sta su un altro host
 * @param archivio file locale in cui conservare lo storico giornaliero
 */
@ConfigurationProperties("stato")
public record ProprietaStato(List<ComponenteMonitorato> componenti, Duration validita, String urlAccesso, Path archivio) {
    private static final Duration VALIDITA_PREDEFINITA = Duration.ofMinutes(5);
    private static final String ACCESSO_PREDEFINITO = "/login";

    /** Un servizio non monitorato non può comparire in un incidente o in una manutenzione. */
    public void verificaMonitorati(List<String> id) {
        var noti = componenti.stream().map(ComponenteMonitorato::id).toList();
        if (id == null || !id.stream().allMatch(noti::contains)) {
            throw new IllegalArgumentException("Uno dei servizi indicati non è monitorato");
        }
    }

    public ProprietaStato {
        // Una variabile d'ambiente presente ma vuota (come nel .env) vale quanto una variabile assente.
        validita = validita == null ? VALIDITA_PREDEFINITA : validita;
        urlAccesso = urlAccesso == null || urlAccesso.isBlank() ? ACCESSO_PREDEFINITO : urlAccesso.strip();
        archivio = archivio == null || archivio.toString().isBlank()
                ? Path.of(System.getProperty("user.home"), ".picus", "stato", "giorni.json") : archivio;
        archivio = archivio.toAbsolutePath().normalize();
        if (archivio.getFileName() == null) {
            throw new IllegalArgumentException("stato.archivio deve indicare un file");
        }
        Set<String> visti = new HashSet<>();
        componenti = componenti == null ? List.of() : componenti.stream().filter(c -> c.urlHealth() != null).toList();
        if (componenti.isEmpty()) {
            throw new IllegalArgumentException("Serve almeno un componente attivo in stato.componenti");
        }
        for (ComponenteMonitorato componente : componenti) {
            if (!visti.add(componente.id())) {
                throw new IllegalArgumentException("Componente duplicato in stato.componenti: " + componente.id());
            }
        }
        if (validita.isNegative() || validita.isZero()) {
            throw new IllegalArgumentException("stato.validita deve essere una durata positiva");
        }
        if (!Indirizzi.percorsoOWeb(urlAccesso)) {
            throw new IllegalArgumentException("stato.url-accesso deve essere un percorso (/login) o un indirizzo http o https");
        }
    }
}
