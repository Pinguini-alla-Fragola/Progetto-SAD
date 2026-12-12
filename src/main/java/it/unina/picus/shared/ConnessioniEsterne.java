package it.unina.picus.shared;

import java.net.URI;
import java.util.List;

/**
 * Indirizzi esterni che le pagine di un modulo leggono con {@code fetch}. {@code SecurityConfig} aggiunge la loro
 * origine alla direttiva {@code connect-src} della Content Security Policy, che altrimenti consente solo lo stesso
 * host; non conosce i moduli né i loro indirizzi.
 */
@FunctionalInterface
public interface ConnessioniEsterne {

    /**
     * Indirizzi da leggere. Contano solo schema, host e porta; un indirizzo che non è http o https è ignorato.
     *
     * @return indirizzi assoluti, vuota se il modulo non legge nulla da altri host
     */
    List<URI> indirizzi();
}
