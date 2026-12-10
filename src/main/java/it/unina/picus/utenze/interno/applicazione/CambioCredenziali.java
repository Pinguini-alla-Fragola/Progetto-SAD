package it.unina.picus.utenze.interno.applicazione;

import java.util.Objects;

import it.unina.picus.shared.AvvisoSicurezza;

/**
 * Evento pubblicato nella transazione che cambia le credenziali di un account, perché il titolare ne riceva l'avviso
 * dopo il commit ({@link AvvisiCambioCredenziali}).
 *
 * @param email indirizzo a cui va l'avviso; per il cambio di email, quello di prima
 * @param avviso cambio avvenuto
 */
record CambioCredenziali(String email, AvvisoSicurezza avviso) {

    CambioCredenziali {
        Objects.requireNonNull(email, "email");
        Objects.requireNonNull(avviso, "avviso");
    }
}
