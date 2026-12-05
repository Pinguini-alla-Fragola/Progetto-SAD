package it.unina.picus.richieste.interno.dominio;

import java.security.MessageDigest;
import java.util.Arrays;

/**
 * Impronta della descrizione scritta dalla OPT, calcolata prima dell'oscuramento (#257): riconosce il ritento dello
 * stesso invio anche quando due descrizioni diverse danno lo stesso testo oscurato, senza conservare l'originale.
 * È un HMAC-SHA256 di 32 byte; il confronto richiede un tempo che non dipende dal contenuto.
 */
public final class ImprontaDescrizione {
    /** Lunghezza in byte di un HMAC-SHA256. */
    public static final int LUNGHEZZA = 32;

    private final byte[] valore;

    /**
     * Crea l'impronta da un HMAC già calcolato.
     *
     * @param valore i 32 byte dell'HMAC, copiati
     * @throws IllegalArgumentException se il valore manca o non è lungo 32 byte
     */
    public ImprontaDescrizione(byte[] valore) {
        if (valore == null || valore.length != LUNGHEZZA) {
            throw new IllegalArgumentException("L'impronta deve essere lunga " + LUNGHEZZA + " byte");
        }
        this.valore = valore.clone();
    }

    /** {@return copia dei byte dell'impronta, da salvare} */
    public byte[] valore() {
        return valore.clone();
    }

    @Override
    public boolean equals(Object altro) {
        return altro instanceof ImprontaDescrizione impronta && MessageDigest.isEqual(valore, impronta.valore);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(valore);
    }

    /** Il valore non compare nei log. */
    @Override
    public String toString() {
        return "ImprontaDescrizione[" + LUNGHEZZA + " byte]";
    }
}
