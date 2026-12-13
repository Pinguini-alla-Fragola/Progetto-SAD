package it.unina.picus.monitoraggio.interno.dominio;

import java.util.List;

/**
 * Una scheda nell'elenco degli invii di un trimestre: i suoi riferimenti e i nomi delle figure professionali
 * dichiarate, senza gli altri dati.
 *
 * @param sintesi riferimenti della scheda
 * @param figure nomi delle figure dichiarate dall'operatore, nell'ordine dell'elenco del Banco; vuoti per le OPT
 */
public record SchedaInElenco(SchedaSintesi sintesi, List<String> figure) {

    /**
     * @param sintesi riferimenti della scheda
     * @param figure nomi delle figure dichiarate
     */
    public SchedaInElenco {
        figure = List.copyOf(figure);
    }
}
