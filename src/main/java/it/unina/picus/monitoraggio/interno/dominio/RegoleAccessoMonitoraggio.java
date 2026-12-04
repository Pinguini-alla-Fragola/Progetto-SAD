package it.unina.picus.monitoraggio.interno.dominio;

import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;

import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;

import static it.unina.picus.shared.ControlloAccesso.richiedi;

/**
 * Controlli comuni alle regole di accesso del monitoraggio: identità completa, ruolo ammesso e relazione
 * con la risorsa richiesta. {@link RegoleAccessoScheda} e {@link RegoleAccessoConteggi} li compongono.
 *
 * <p>La classe resta nel modulo, e non in {@code shared}, perché usa i ruoli di {@code utenze.api}.
 * Un'identità incompleta, senza account o senza ruolo, non ha mai accesso. Un accesso non consentito
 * lancia {@link SecurityException}, che il livello web traduce in {@code 403} senza restituire dati.
 */
public final class RegoleAccessoMonitoraggio {

    static final Set<RuoloUtente> SOLO_BANCO = Set.of(RuoloUtente.BANCO);

    /** Il Banco, qualunque sia la risorsa richiesta. Il secondo argomento è il titolare della risorsa. */
    static final BiPredicate<IdentitaAutenticata, UUID> E_BANCO =
            (attore, titolareId) -> attore.ruolo() == RuoloUtente.BANCO;

    private RegoleAccessoMonitoraggio() {
    }

    /**
     * Riserva al Banco la gestione della configurazione del monitoraggio: le versioni delle categorie di
     * entrambi i tracciati e le regole di correzione dei conteggi.
     *
     * @param attore identità verificata della sessione
     * @throws SecurityException se l'identità è incompleta o l'attore non è il Banco
     */
    public static void verificaGestioneConfigurazione(IdentitaAutenticata attore) {
        richiediRuolo(attore, SOLO_BANCO, "Operazione riservata al Banco");
    }

    /**
     * Il titolare della risorsa: stesso ruolo e stesso account. Con titolare {@code null}, per esempio
     * «tutte le OPT» o una scheda assente, il risultato è {@code false}, mai {@code true}.
     */
    static BiPredicate<IdentitaAutenticata, UUID> titolare(RuoloUtente ruolo) {
        return (attore, titolareId) -> attore.ruolo() == ruolo && attore.accountId().equals(titolareId);
    }

    static void richiediRuolo(IdentitaAutenticata attore, Set<RuoloUtente> ammessi, String messaggio) {
        richiedi(identitaCompleta(attore) && ammessi.contains(attore.ruolo()), messaggio);
    }

    /** Valuta la relazione con la risorsa solo su un'identità completa. */
    static void richiediRelazione(BiPredicate<IdentitaAutenticata, UUID> politica, IdentitaAutenticata attore,
                                  UUID titolareId, String messaggio) {
        richiedi(identitaCompleta(attore) && politica.test(attore, titolareId), messaggio);
    }

    private static boolean identitaCompleta(IdentitaAutenticata attore) {
        return attore != null && attore.accountId() != null && attore.ruolo() != null;
    }
}
