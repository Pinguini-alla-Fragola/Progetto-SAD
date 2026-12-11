package it.unina.picus.catalogo.interno.dominio;

import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

import java.util.UUID;
import java.util.function.Predicate;

/**
 * Regole di autorizzazione del catalogo: gestione delle misure (#46) e offerta delle OPT (#47).
 *
 * <p>Le politiche sono espresse tramite predicati componibili sull'identità verificata dal
 * server e delegano il diniego a {@link ControlloAccesso}, così da sollevare
 * {@link it.unina.picus.shared.AccessoNegatoException} senza esporre dettagli interni.</p>
 */
public final class RegoleAccessoCatalogo {

    private static final Predicate<IdentitaAutenticata> E_BANCO =
            attore -> attore != null
                    && attore.accountId() != null
                    && attore.ruolo() == RuoloUtente.BANCO;

    private static final Predicate<IdentitaAutenticata> E_OPT =
            attore -> attore != null
                    && attore.accountId() != null
                    && attore.ruolo() == RuoloUtente.OPT;

    private RegoleAccessoCatalogo() {
    }

    /**
     * Verifica che l'attore possa leggere l'offerta di una OPT: il Banco, oppure la OPT stessa.
     *
     * @param attore identità verificata della sessione corrente
     * @param optId OPT di cui si legge l'offerta
     * @throws it.unina.picus.shared.AccessoNegatoException negli altri casi
     */
    public static void verificaLetturaOfferta(IdentitaAutenticata attore, UUID optId) {
        boolean titolare = E_OPT.test(attore) && attore.accountId().equals(optId);
        ControlloAccesso.richiedi(E_BANCO.test(attore) || titolare, "Consultazione dell'offerta non consentita");
    }

    /**
     * Verifica che l'attore sia una OPT, l'unico ruolo che dichiara o ritira la propria offerta.
     *
     * @param attore identità verificata della sessione corrente
     * @return identificativo della OPT
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è una OPT
     */
    public static UUID verificaOpt(IdentitaAutenticata attore) {
        ControlloAccesso.richiedi(E_OPT.test(attore), "Comando riservato alle OPT");
        return attore.accountId();
    }

    /**
     * Verifica che la OPT abbia un profilo attivo abilitato a dichiarare l'offerta.
     *
     * @param abilitato esito della lettura bloccante del profilo OPT
     * @throws it.unina.picus.shared.AccessoNegatoException se il profilo manca o non è di una OPT
     */
    public static void verificaProfiloOpt(boolean abilitato) {
        ControlloAccesso.richiedi(abilitato, "Profilo OPT non abilitato");
    }

    /**
     * Verifica che l'attore autenticato possieda il ruolo del Banco di coordinamento.
     *
     * @param attore identità verificata della sessione corrente
     * @throws it.unina.picus.shared.AccessoNegatoException se l'identità è mancante, incompleta
     *                                                      o appartiene a un ruolo diverso da {@link RuoloUtente#BANCO}
     */
    public static void verificaBanco(IdentitaAutenticata attore) {
        ControlloAccesso.richiedi(E_BANCO.test(attore), "Gestione del catalogo riservata al Banco");
    }
}
