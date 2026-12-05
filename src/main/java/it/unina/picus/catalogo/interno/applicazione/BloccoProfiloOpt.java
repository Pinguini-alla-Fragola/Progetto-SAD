package it.unina.picus.catalogo.interno.applicazione;

import it.unina.picus.shared.AccessoNegatoException;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;

import java.util.UUID;

/**
 * Lock del profilo della OPT, comune ai comandi sull'offerta e sulle fasce: li serializza per la stessa OPT e
 * impedisce che una revoca concorrente li superi prima del commit.
 */
final class BloccoProfiloOpt {

    private BloccoProfiloOpt() {
    }

    /**
     * Blocca il profilo attivo della OPT fino al commit della transazione chiamante.
     *
     * @param utenze contratto delle utenze
     * @param optId OPT autenticata
     * @param misuraId misura del comando
     * @throws AccessoNegatoException se l'account non è una OPT attiva con profilo
     */
    static void blocca(UtenzeApi utenze, UUID optId, long misuraId) {
        utenze.bloccaProfiloPerMisura(optId, misuraId).filter(profilo -> profilo.tipo() == TipoErogatore.OPT)
                .orElseThrow(() -> new AccessoNegatoException("Profilo OPT non abilitato"));
    }
}
