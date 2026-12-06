package it.unina.picus.registro.interno.dominio;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Una voce del registro delle operazioni. Contiene solo identificativi, mai contenuti: l'indirizzo IP e la risorsa si
 * conservano soltanto se hanno la forma attesa, altrimenti restano vuoti, così nessun valore inviato dal client entra
 * nel registro com'è.
 *
 * @param istante istante dell'operazione, al microsecondo come nel database
 * @param operazione codice dell'operazione
 * @param esito esito dell'operazione
 * @param accountId account che ha eseguito l'operazione; {@code null} se non noto
 * @param ruolo ruolo dell'account; {@code null} se non noto
 * @param indirizzoIp indirizzo IPv4 o IPv6 del client; {@code null} se non disponibile
 * @param risorsa identificativo della risorsa coinvolta; {@code null} se non indicato
 */
public record VoceRegistro(Instant istante, String operazione, EsitoOperazione esito, UUID accountId,
        RuoloUtente ruolo, String indirizzoIp, String risorsa) {

    /** Al più 45 caratteri, la forma testuale più lunga di un indirizzo IPv6. */
    private static final Pattern FORMA_INDIRIZZO_IP = Pattern.compile("[0-9A-Fa-f:.]{2,45}");
    private static final Pattern FORMA_RISORSA = Pattern.compile("[0-9A-Za-z_-]{1,64}");

    public VoceRegistro {
        Objects.requireNonNull(istante, "istante");
        Objects.requireNonNull(operazione, "operazione");
        Objects.requireNonNull(esito, "esito");
        istante = istante.truncatedTo(ChronoUnit.MICROS);
        indirizzoIp = senzaZonaSeValido(indirizzoIp);
        risorsa = risorsa == null || !FORMA_RISORSA.matcher(risorsa).matches() ? null : risorsa;
    }

    /** Toglie l'eventuale zona di un indirizzo IPv6 ({@code fe80::1%eth0}): non serve a riconoscere il client. */
    private static String senzaZonaSeValido(String valore) {
        if (valore == null) {
            return null;
        }
        int zona = valore.indexOf('%');
        String indirizzo = zona < 0 ? valore : valore.substring(0, zona);
        return FORMA_INDIRIZZO_IP.matcher(indirizzo).matches() ? indirizzo : null;
    }
}
