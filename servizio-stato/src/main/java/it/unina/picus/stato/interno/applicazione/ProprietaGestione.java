package it.unina.picus.stato.interno.applicazione;

import java.nio.file.Path;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configurazione {@code stato.gestione}: chi può pubblicare gli incidenti e dove restano conservati.
 *
 * @param token             segreto condiviso dal team per le operazioni di scrittura; se vuoto la gestione è disattivata
 * @param archivioIncidenti file JSON degli incidenti; se vuoto sta accanto allo storico giornaliero
 * @param archivioManutenzioni file JSON delle manutenzioni; se vuoto sta accanto allo storico giornaliero
 */
@ConfigurationProperties("stato.gestione")
public record ProprietaGestione(String token, Path archivioIncidenti, Path archivioManutenzioni) {
    private static final int LUNGHEZZA_MINIMA_TOKEN = 32;

    public ProprietaGestione {
        // Una variabile d'ambiente presente ma vuota (come nel .env) vale quanto una variabile assente.
        token = token == null ? "" : token.strip();
        if (!token.isEmpty() && token.length() < LUNGHEZZA_MINIMA_TOKEN) {
            throw new IllegalArgumentException(
                    "stato.gestione.token deve avere almeno " + LUNGHEZZA_MINIMA_TOKEN + " caratteri");
        }
        archivioIncidenti = percorso(archivioIncidenti);
        archivioManutenzioni = percorso(archivioManutenzioni);
    }

    private static Path percorso(Path archivio) {
        return archivio == null || archivio.toString().isBlank() ? null : archivio.toAbsolutePath().normalize();
    }

    public boolean abilitata() {
        return !token.isEmpty();
    }
}
