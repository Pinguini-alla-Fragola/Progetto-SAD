package it.unina.picus.monitoraggio.interno.dominio;

import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;

import it.unina.picus.monitoraggio.api.MonitoraggioApi;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;

import static it.unina.picus.shared.ControlloAccesso.richiedi;

/**
 * Regole di accesso ai conteggi trimestrali delle OPT e alla relativa configurazione (#28, #172).
 */
public final class RegoleAccessoConteggi {

    private static final Set<RuoloUtente> SOLO_OPT = Set.of(RuoloUtente.OPT);
    private static final Set<RuoloUtente> SOLO_BANCO = Set.of(RuoloUtente.BANCO);

    private static final BiPredicate<IdentitaAutenticata, UUID> E_BANCO =
        (attore, optId) -> attore.ruolo() == RuoloUtente.BANCO;

    private static final BiPredicate<IdentitaAutenticata, UUID> E_OPT_TITOLARE =
        (attore, optId) -> attore.ruolo() == RuoloUtente.OPT
            && attore.accountId().equals(optId);

    private static final BiPredicate<IdentitaAutenticata, UUID> PUO_CONSULTARE =
        E_BANCO.or(E_OPT_TITOLARE);

    private RegoleAccessoConteggi() {
    }

    /** Registrazione dei conteggi: riservata alla OPT, che dichiara i propri. */
    public static void verificaRegistrazione(IdentitaAutenticata attore) {
        richiediRuolo(attore, SOLO_OPT, "Operazione riservata alle OPT");
    }

    /** Configurazione delle categorie TM-OPT-01 e delle regole di correzione: riservata al Banco. */
    public static void verificaBanco(IdentitaAutenticata attore) {
        richiediRuolo(attore, SOLO_BANCO, "Operazione riservata al Banco");
    }

    /** Consultazione dei conteggi: il Banco per una qualsiasi OPT o per tutte, una OPT solo per sé. */
    public static void verificaConsultazione(IdentitaAutenticata attore, UUID optId) {
        richiedi(identitaCompleta(attore) && PUO_CONSULTARE.test(attore, optId), "Accesso negato ai conteggi");
    }

    private static void richiediRuolo(IdentitaAutenticata attore, Set<RuoloUtente> ammessi, String messaggio) {
        richiedi(identitaCompleta(attore) && ammessi.contains(attore.ruolo()), messaggio);
    }

    private static boolean identitaCompleta(IdentitaAutenticata attore) {
        return attore != null && attore.accountId() != null && attore.ruolo() != null;
    }
}
