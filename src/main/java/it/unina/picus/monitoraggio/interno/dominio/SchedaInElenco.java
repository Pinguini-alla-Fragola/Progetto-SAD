package it.unina.picus.monitoraggio.interno.dominio;

/**
 * Una scheda nell'elenco degli invii di un trimestre: i suoi riferimenti e la figura professionale dichiarata, senza
 * gli altri dati.
 *
 * @param sintesi riferimenti della scheda
 * @param tipologia figura professionale dichiarata dall'operatore; {@code null} per le OPT
 */
public record SchedaInElenco(SchedaSintesi sintesi, TipologiaOperatore tipologia) {}
