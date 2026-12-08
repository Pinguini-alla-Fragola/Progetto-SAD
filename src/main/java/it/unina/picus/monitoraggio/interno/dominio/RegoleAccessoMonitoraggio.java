package it.unina.picus.monitoraggio.interno.dominio;

import java.util.UUID;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Regole di accesso alle schede trimestrali. La scheda di un operatore contiene dati personali, contrattuali ed
 * economici: la invia e la rettifica solo il titolare, la consultano il titolare e il Banco. Lo stesso vale per i
 * conteggi di una OPT. L'identità arriva dalla sessione e il titolare dai dati salvati, mai da parametri del client.
 *
 * <p>Ciò che non è espressamente consentito è negato e un'identità incompleta non ha mai accesso. Un accesso non
 * consentito lancia {@link SecurityException}, che il livello web traduce in {@code 403} senza restituire dati.
 */
public final class RegoleAccessoMonitoraggio {

    private RegoleAccessoMonitoraggio() {
    }

    /**
     * Compilazione, invio, rettifica ed elenco delle proprie schede: operatori e OPT, ciascuno per sé.
     *
     * @param attore identità verificata della sessione
     * @return il tipo di scheda che l'attore compila
     * @throws SecurityException se l'identità è incompleta o l'attore è il Banco
     */
    public static TipoScheda verificaCompilatore(IdentitaAutenticata attore) {
        richiedi(completa(attore), "Operazione riservata a operatori e OPT");
        return TipoScheda.di(attore.ruolo())
                .orElseThrow(() -> new SecurityException("Operazione riservata a operatori e OPT"));
    }

    /**
     * Riepilogo del trimestre, file scaricabili e regole delle rettifiche: riservati al Banco.
     *
     * @param attore identità verificata della sessione
     * @throws SecurityException se l'identità è incompleta o l'attore non è il Banco
     */
    public static void verificaBanco(IdentitaAutenticata attore) {
        richiedi(completa(attore) && attore.ruolo() == RuoloUtente.BANCO, "Operazione riservata al Banco");
    }

    /**
     * Consultazione di una scheda: il Banco oppure il titolare, e nessun altro.
     *
     * @param attore identità verificata della sessione
     * @param autoreId account titolare della scheda, oppure {@code null} se la scheda non esiste
     * @throws SecurityException se l'attore non è il Banco né il titolare
     */
    public static void verificaConsultazione(IdentitaAutenticata attore, UUID autoreId) {
        richiedi(completa(attore) && (attore.ruolo() == RuoloUtente.BANCO || titolare(attore, autoreId)),
                "Accesso negato alla scheda");
    }

    /**
     * Rettifica di una scheda: solo il titolare. Chi non lo è riceve lo stesso rifiuto per la scheda di un altro e per
     * una scheda che non esiste.
     *
     * @param attore identità verificata della sessione
     * @param autoreId account titolare della scheda, oppure {@code null} se la scheda non esiste
     * @throws SecurityException se l'attore non è il titolare
     */
    public static void verificaRettifica(IdentitaAutenticata attore, UUID autoreId) {
        richiedi(completa(attore) && titolare(attore, autoreId), "Solo chi ha inviato la scheda può rettificarla");
    }

    private static boolean titolare(IdentitaAutenticata attore, UUID autoreId) {
        return attore.ruolo() != RuoloUtente.BANCO && attore.accountId().equals(autoreId);
    }

    private static boolean completa(IdentitaAutenticata attore) {
        return attore != null && attore.accountId() != null && attore.ruolo() != null;
    }

    private static void richiedi(boolean consentito, String messaggio) {
        if (!consentito) {
            throw new SecurityException(messaggio);
        }
    }
}
