package it.unina.picus.shared;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.HexFormat;

/**
 * Origine di una richiesta per i limiti: l'indirizzo IPv4 oppure la rete /64 di un indirizzo IPv6, che di norma è tutta
 * di uno stesso cliente. Serve solo a contare: il registro delle operazioni conserva l'indirizzo intero.
 */
public final class OrigineRichiesta {

    private static final int BYTE_RETE_IPV6 = 8;

    private OrigineRichiesta() {
    }

    /**
     * Origine da usare come chiave di un limite.
     *
     * @param indirizzo indirizzo del cliente, può essere nullo
     * @return l'indirizzo IPv4 invariato, la rete /64 di un IPv6, vuoto se l'indirizzo manca
     */
    public static String di(String indirizzo) {
        if (indirizzo == null || indirizzo.indexOf(':') < 0) {
            return indirizzo == null ? "" : indirizzo;
        }
        try {
            // ofLiteral non interroga mai il DNS; un IPv4 scritto in IPv6 torna un indirizzo IPv4
            InetAddress letto = InetAddress.ofLiteral(indirizzo);
            return letto instanceof Inet6Address
                    ? HexFormat.of().formatHex(letto.getAddress(), 0, BYTE_RETE_IPV6) + "/64"
                    : letto.getHostAddress();
        } catch (IllegalArgumentException nonUnIndirizzo) {
            return indirizzo;
        }
    }
}
