package it.unina.picus.rendicontazione.dominio;

import java.util.UUID;

import it.unina.picus.rendicontazione.comune.AccessoNegatoException;
import it.unina.picus.rendicontazione.comune.ControlloAccesso;
import it.unina.picus.rendicontazione.comune.IdentitaAutenticata;
import it.unina.picus.rendicontazione.comune.Ruolo;

/**
 * Regole di accesso alle schede trimestrali. La scheda di un operatore contiene dati personali, contrattuali ed
 * economici: la invia e la rettifica solo il titolare, la consultano il titolare e il Banco. Lo stesso vale per i
 * conteggi di una OPT. L'identità arriva dalla sessione e il titolare dai dati salvati, mai da parametri del client.
 *
 * <p>Ciò che non è espressamente consentito è negato e un'identità incompleta non ha mai accesso. Un accesso non
 * consentito passa da {@link ControlloAccesso}, che il livello web traduce in {@code 403} senza restituire dati.
 */
public final class RegoleAccessoMonitoraggio {

    private static final String RISERVATA_COMPILATORI = "Operazione riservata a operatori e OPT";

    private RegoleAccessoMonitoraggio() {
    }

    /**
     * Compilazione, invio, rettifica ed elenco delle proprie schede: operatori e OPT, ciascuno per sé.
     *
     * @param attore identità verificata della sessione
     * @return il tipo di scheda che l'attore compila
     * @throws AccessoNegatoException se l'identità è incompleta o l'attore è il Banco
     */
    public static TipoScheda verificaCompilatore(IdentitaAutenticata attore) {
        ControlloAccesso.richiedi(completa(attore), RISERVATA_COMPILATORI);
        return TipoScheda.di(attore.ruolo()).orElseThrow(() -> new AccessoNegatoException(RISERVATA_COMPILATORI));
    }

    /**
     * Riepilogo del trimestre, file scaricabili e regole delle rettifiche: riservati al Banco.
     *
     * @param attore identità verificata della sessione
     * @throws AccessoNegatoException se l'identità è incompleta o l'attore non è il Banco
     */
    public static void verificaBanco(IdentitaAutenticata attore) {
        ControlloAccesso.richiedi(completa(attore) && attore.ruolo() == Ruolo.BANCO,
                "Operazione riservata al Banco");
    }

    /**
     * Consultazione di una scheda: il Banco oppure il titolare, e nessun altro.
     *
     * @param attore identità verificata della sessione
     * @param autoreId account titolare della scheda, oppure {@code null} se la scheda non esiste
     * @throws AccessoNegatoException se l'attore non è il Banco né il titolare
     */
    public static void verificaConsultazione(IdentitaAutenticata attore, UUID autoreId) {
        ControlloAccesso.richiedi(
                completa(attore) && (attore.ruolo() == Ruolo.BANCO || titolare(attore, autoreId)),
                "Accesso negato alla scheda");
    }

    /**
     * Rettifica di una scheda: solo il titolare. Chi non lo è riceve lo stesso rifiuto per la scheda di un altro e per
     * una scheda che non esiste.
     *
     * @param attore identità verificata della sessione
     * @param autoreId account titolare della scheda, oppure {@code null} se la scheda non esiste
     * @throws AccessoNegatoException se l'attore non è il titolare
     */
    public static void verificaRettifica(IdentitaAutenticata attore, UUID autoreId) {
        ControlloAccesso.richiedi(completa(attore) && titolare(attore, autoreId),
                "Solo chi ha inviato la scheda può rettificarla");
    }

    private static boolean titolare(IdentitaAutenticata attore, UUID autoreId) {
        return attore.ruolo() != Ruolo.BANCO && attore.accountId().equals(autoreId);
    }

    private static boolean completa(IdentitaAutenticata attore) {
        return attore != null && attore.accountId() != null && attore.ruolo() != null;
    }
}
