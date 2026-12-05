package it.unina.picus.richieste.interno.applicazione;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;

/** Regole comuni alle consultazioni in blocco di pratiche e contatti. */
final class ConsultazioneInBlocco {

    /** Limite di elementi per consultazione, pari al massimo di avvisi mostrati insieme. */
    static final int MASSIMO = 200;

    private ConsultazioneInBlocco() {
    }

    /**
     * Toglie identificativi nulli e ripetuti, mantenendo l'ordine della richiesta.
     *
     * @param ids identificativi ricevuti, anche {@code null}
     * @param troppi messaggio dell'errore sul campo {@code ids} oltre il limite
     * @return identificativi distinti nell'ordine ricevuto
     * @throws DatiRichiestaNonValidiException se gli identificativi superano {@link #MASSIMO}
     */
    static List<UUID> identificativi(Collection<UUID> ids, String troppi) {
        List<UUID> ordinati = ids == null ? List.of() : ids.stream().filter(Objects::nonNull).distinct().toList();
        if (ordinati.size() > MASSIMO) {
            throw new DatiRichiestaNonValidiException(Map.of("ids", troppi));
        }
        return ordinati;
    }

    /**
     * Riporta gli elementi trovati nell'ordine degli identificativi, omettendo assenti e non consentiti.
     *
     * @param ordinati identificativi nell'ordine della richiesta
     * @param trovati elementi letti in blocco, in qualsiasi ordine
     * @param id identificativo di ciascun elemento
     * @param consentito regola di accesso dell'attore
     * @param <T> tipo degli elementi
     * @return elementi consultabili nell'ordine richiesto
     */
    static <T> List<T> nellOrdine(List<UUID> ordinati, Collection<T> trovati, Function<T, UUID> id,
            Predicate<T> consentito) {
        Map<UUID, T> perId = new HashMap<>();
        trovati.forEach(elemento -> perId.put(id.apply(elemento), elemento));
        return ordinati.stream().map(perId::get)
                .filter(elemento -> elemento != null && consentito.test(elemento))
                .toList();
    }
}
