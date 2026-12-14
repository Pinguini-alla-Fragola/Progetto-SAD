package it.unina.picus.catalogo.interno.dominio;

import it.unina.picus.catalogo.api.CatalogoApi.FasciaSettimanale;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Regole sugli orari settimanali di una misura offerta, prima di salvarli. */
public final class OrarioSettimanale {

    private static final Comparator<FasciaSettimanale> CRONOLOGICO = Comparator.comparingInt(FasciaSettimanale::giorno)
            .thenComparing(FasciaSettimanale::inizio).thenComparing(FasciaSettimanale::fine);

    private OrarioSettimanale() {}

    /**
     * Ordina le fasce per giorno e ora e unisce quelle dello stesso giorno che si sovrappongono o si toccano, così il
     * Banco legge «09:00–12:00» e non «09:00–11:00, 10:00–12:00».
     *
     * @param fasce fasce già valide una per una, in qualsiasi ordine
     * @return fasce distinte e ordinate, senza sovrapposizioni
     */
    public static List<FasciaSettimanale> normalizza(List<FasciaSettimanale> fasce) {
        List<FasciaSettimanale> unite = new ArrayList<>();
        for (FasciaSettimanale fascia : fasce.stream().sorted(CRONOLOGICO).toList()) {
            FasciaSettimanale ultima = unite.isEmpty() ? null : unite.getLast();
            if (ultima != null && ultima.giorno() == fascia.giorno() && fascia.inizio().compareTo(ultima.fine()) <= 0) {
                if (fascia.fine().compareTo(ultima.fine()) > 0) {
                    unite.set(unite.size() - 1, new FasciaSettimanale(ultima.giorno(), ultima.inizio(), fascia.fine()));
                }
            } else {
                unite.add(fascia);
            }
        }
        return List.copyOf(unite);
    }
}
