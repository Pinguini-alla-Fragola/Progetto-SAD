package it.unina.picus.richieste.web;

import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import it.unina.picus.catalogo.api.CatalogoApi.Comune;
import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.utenze.api.NomiAccountApi;

/**
 * Nomi leggibili delle OPT e dei comuni citati in una pagina di richieste del Banco, letti in blocco: il numero di
 * query non cresce con la pagina.
 */
final class NomiDellaPagina {
    static final String OPT_NON_DISPONIBILE = "OPT non disponibile";

    private final Map<UUID, String> opt;
    private final Map<String, Comune> comuni;

    private NomiDellaPagina(Map<UUID, String> opt, Map<String, Comune> comuni) {
        this.opt = opt;
        this.comuni = comuni;
    }

    /**
     * Legge i nomi citati nella pagina.
     *
     * @param utenze nomi visualizzati degli account
     * @param catalogo comuni censiti
     * @param titolari account delle OPT della pagina
     * @param codiciComuni codici dei comuni della pagina
     * @return nomi letti con una query per tipo, nessuna se la pagina non ne cita
     */
    static NomiDellaPagina leggi(NomiAccountApi utenze, ConsultazioneCatalogoApi catalogo,
            Collection<UUID> titolari, Collection<String> codiciComuni) {
        Set<UUID> account = titolari.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        Set<String> codici = codiciComuni.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        return new NomiDellaPagina(account.isEmpty() ? Map.of() : utenze.nomiVisualizzati(account),
                codici.isEmpty() ? Map.of() : catalogo.cercaComuni(codici));
    }

    /** {@return nome della OPT, oppure un'etichetta neutra se l'account non è più risolto} */
    String opt(UUID titolareId) {
        return titolareId == null ? OPT_NON_DISPONIBILE : opt.getOrDefault(titolareId, OPT_NON_DISPONIBILE);
    }

    /** {@return nome del comune, oppure il suo codice se il catalogo non lo risolve} */
    String comune(String codice) {
        return codice == null ? null : Optional.ofNullable(comuni.get(codice)).map(Comune::nome).orElse(codice);
    }
}
