package it.unina.picus.monitoraggio.interno.dominio;

/**
 * Regole di una finestra di rettifica come le salva il Banco, con la revisione che fa rifiutare il salvataggio di chi
 * ha letto regole nel frattempo cambiate.
 *
 * @param finestra abilitazione e scadenza
 * @param revisione revisione delle regole salvate
 */
public record RegoleRettifica(FinestraCorrezioni finestra, long revisione) {}
