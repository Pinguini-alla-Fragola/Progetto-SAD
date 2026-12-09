package it.unina.picus.utenze.interno.dominio;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import it.unina.picus.shared.Testo;
import it.unina.picus.shared.Testo.Impaginazione;

/**
 * Comuni in cui un operatore lavora oltre a quello scelto dal Banco, come li indica nel proprio profilo. Si salvano
 * con il codice canonico del catalogo, senza ripetizioni e senza il comune del Banco, che resta sempre.
 *
 * @param codici codici canonici, nell'ordine in cui l'operatore li ha indicati
 */
public record ComuniDiLavoro(List<String> codici) {

    /** Campo del modulo con i comuni, usato anche negli errori. */
    public static final String CAMPO = "comuni";
    /** Comuni che l'operatore può aggiungere a quello del Banco. */
    public static final int MASSIMO = 15;
    /** Come la colonna {@code codice} di {@code catalogo_comuni}: un codice più lungo non può esistere. */
    private static final int LUNGHEZZA_MAX_CODICE = 50;

    public ComuniDiLavoro {
        codici = List.copyOf(codici);
    }

    /**
     * @param indicati codici inviati dalla pagina; può comparire anche il comune del Banco
     * @param comuneBanco codice canonico del comune scelto dal Banco
     * @param canonico risolve un codice nel codice canonico del catalogo, vuoto se il comune non esiste
     * @return i comuni da salvare
     * @throws ProfiloNonValidoException se un comune non è del catalogo o sono più di {@value #MASSIMO}
     */
    public static ComuniDiLavoro da(List<String> indicati, String comuneBanco,
            Function<String, Optional<String>> canonico) {
        // Ogni comune si cerca nel catalogo: oltre il massimo, più il comune del Banco, non serve cercarli.
        if (indicati.size() > MASSIMO + 1) {
            throw troppi();
        }
        var codici = new LinkedHashSet<String>();
        for (String codice : indicati) {
            codici.add(risolvi(codice, canonico));
        }
        codici.remove(comuneBanco);
        if (codici.size() > MASSIMO) {
            throw troppi();
        }
        return new ComuniDiLavoro(List.copyOf(codici));
    }

    private static String risolvi(String codice, Function<String, Optional<String>> canonico) {
        boolean leggibile = codice != null && !codice.isBlank() && codice.length() <= LUNGHEZZA_MAX_CODICE
                && !Testo.contieneCaratteriDiControllo(codice, Impaginazione.VIETATA);
        return (leggibile ? canonico.apply(codice) : Optional.<String>empty())
                .orElseThrow(() -> new ProfiloNonValidoException(Map.of(CAMPO, "Scegli i comuni dall'elenco")));
    }

    private static ProfiloNonValidoException troppi() {
        return new ProfiloNonValidoException(Map.of(CAMPO,
                "Puoi indicare fino a " + MASSIMO + " comuni oltre a quello scelto dal Banco"));
    }
}
