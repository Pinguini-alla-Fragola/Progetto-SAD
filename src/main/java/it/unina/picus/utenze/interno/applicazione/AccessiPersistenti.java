package it.unina.picus.utenze.interno.applicazione;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import it.unina.picus.utenze.interno.applicazione.AutenticazioneUtenze.AccessoVerificato;

/**
 * «Resta connesso su questo dispositivo» (#532): emette, ripristina e revoca la credenziale del dispositivo, usata solo
 * dagli adattatori web di Utenze. Il valore del cookie è opaco: l'identificativo del dispositivo e un segreto casuale,
 * di cui il server conserva solo l'impronta.
 *
 * <p>Il ripristino riesce solo se il dispositivo non è scaduto, il segreto è quello corrente e l'account è attivo con
 * le stesse credenziali dell'emissione: un cambio o recupero della password, una riattivazione o la rimozione di una
 * passkey da un altro dispositivo lo rendono inutilizzabile. A ogni ripristino il segreto cambia e la scadenza si
 * sposta in avanti della {@link #durata()}.</p>
 */
public interface AccessiPersistenti {

    /**
     * Registra un nuovo dispositivo per l'account appena autenticato.
     *
     * @param accesso accesso appena verificato, con la versione delle credenziali della sessione
     * @return valore del cookie da consegnare al dispositivo
     */
    String emetti(AccessoVerificato accesso);

    /**
     * Ripristina l'accesso dal cookie del dispositivo.
     *
     * @param valore valore del cookie presentato
     * @return accesso ripristinato, oppure vuoto se il cookie non vale più (il dispositivo viene dimenticato)
     */
    Optional<Ripristino> ripristina(String valore);

    /**
     * Dimentica il dispositivo del cookie, per esempio all'uscita. Un valore illeggibile o già revocato non fa nulla.
     *
     * @param valore valore del cookie presentato
     */
    void revoca(String valore);

    /**
     * Dimentica il dispositivo legato a una sessione, anche senza il suo cookie: per esempio all'uscita da una
     * sessione aperta dal dispositivo quando il browser non presenta più il cookie. L'identificativo viene dalla
     * sessione, non dalla richiesta. Un dispositivo già dimenticato non fa nulla.
     *
     * @param dispositivo identificativo conservato nella sessione
     */
    void dimentica(UUID dispositivo);

    /**
     * Porta il dispositivo del cookie alla nuova versione delle credenziali, dopo un cambio fatto da questo stesso
     * dispositivo, come la rimozione di una passkey: gli altri dispositivi restano con la versione di prima.
     *
     * @param valore valore del cookie presentato
     * @param accountId account della sessione
     * @param versionePrecedente versione delle credenziali prima del cambio
     * @param nuovaVersione versione dopo il cambio
     */
    void riallinea(String valore, UUID accountId, long versionePrecedente, long nuovaVersione);

    /**
     * Identificativo del dispositivo scritto nel cookie, senza verificarne il segreto: serve a legare al dispositivo
     * la sessione appena aperta con un cookie già verificato da {@link #emetti} o {@link #ripristina}.
     *
     * @param valore valore del cookie
     * @return identificativo del dispositivo, se il valore è leggibile
     */
    Optional<UUID> dispositivo(String valore);

    /**
     * Vero finché il dispositivo resta connesso: un'uscita, una revoca o un segreto rubato lo dimenticano, e con lui
     * chiudono le sessioni che vi sono legate.
     *
     * @param dispositivo identificativo del dispositivo
     * @param accountId account della sessione
     * @return vero se il dispositivo dell'account è ancora registrato
     */
    boolean connesso(UUID dispositivo, UUID accountId);

    /** @return per quanto tempo il dispositivo resta connesso dall'ultimo utilizzo */
    Duration durata();

    /**
     * Esito di un ripristino.
     *
     * @param accesso identità dell'account e versione delle credenziali con cui aprire la sessione
     * @param nuovoValore nuovo valore del cookie; vuoto se il segreto non è cambiato, per una richiesta partita insieme
     *        a quella che lo ha appena ruotato
     */
    record Ripristino(AccessoVerificato accesso, Optional<String> nuovoValore) {

        @Override
        public String toString() {
            return "Ripristino[accesso=" + accesso + ", nuovoValore=" + (nuovoValore.isPresent() ? "***" : "-") + "]";
        }
    }
}
