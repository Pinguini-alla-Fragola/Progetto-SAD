package it.unina.picus.monitoraggio.interno.dominio;

import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;

import it.unina.picus.monitoraggio.api.ConteggiOptApi;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;

import static it.unina.picus.monitoraggio.interno.dominio.RegoleAccessoMonitoraggio.E_BANCO;
import static it.unina.picus.monitoraggio.interno.dominio.RegoleAccessoMonitoraggio.richiediRelazione;
import static it.unina.picus.monitoraggio.interno.dominio.RegoleAccessoMonitoraggio.richiediRuolo;
import static it.unina.picus.monitoraggio.interno.dominio.RegoleAccessoMonitoraggio.titolare;

/**
 * Regole di accesso ai conteggi trimestrali delle OPT (#28, criterio 5).
 *
 * <p>La OPT registra e consulta i propri conteggi. Il Banco consulta quelli di qualsiasi OPT e
 * quelli di tutte insieme. Gli operatori non hanno accesso. L'identità arriva dalla sessione,
 * mai da parametri del client. Un accesso non consentito lancia {@link SecurityException}, che il
 * livello web traduce in {@code 403} senza restituire dati. Un'identità incompleta non ha mai accesso.
 *
 * @see ConteggiOptApi
 */
public final class RegoleAccessoConteggi {

    private static final Set<RuoloUtente> SOLO_OPT = Set.of(RuoloUtente.OPT);

    // Relazioni con i conteggi richiesti. Il secondo argomento è la OPT richiesta, null per tutte:
    // in quel caso la OPT non è titolare e resta solo il Banco.
    private static final BiPredicate<IdentitaAutenticata, UUID> PUO_CONSULTARE =
            E_BANCO.or(titolare(RuoloUtente.OPT));

    private RegoleAccessoConteggi() {
    }

    /**
     * Registrazione dei conteggi: riservata alla OPT, che dichiara i propri.
     *
     * @param attore identità verificata della sessione
     * @throws SecurityException se l'identità è incompleta o l'attore non è una OPT
     * @see ConteggiOptApi#registraConteggiOpt
     */
    public static void verificaRegistrazione(IdentitaAutenticata attore) {
        richiediRuolo(attore, SOLO_OPT, "Operazione riservata alle OPT");
    }

    /**
     * Consultazione dei conteggi: il Banco per una qualsiasi OPT o per tutte, una OPT solo per sé.
     * Una OPT che chiede «tutte le OPT» è negata, perché quella vista è riservata al Banco.
     *
     * @param attore identità verificata della sessione
     * @param optId account della OPT richiesta, oppure {@code null} per tutte le OPT
     * @throws SecurityException se l'identità è incompleta o l'attore non è autorizzato alla vista richiesta
     * @see ConteggiOptApi#consultaConteggiOpt
     */
    public static void verificaConsultazione(IdentitaAutenticata attore, UUID optId) {
        richiediRelazione(PUO_CONSULTARE, attore, optId, "Accesso negato ai conteggi");
    }
}
