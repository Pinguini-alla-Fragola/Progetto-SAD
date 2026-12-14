package it.unina.picus.monitoraggio.interno.dominio;

/**
 * Destinatari finali con caratteristiche che possono sovrapporsi: ciascun numero conta persone già incluse nel totale.
 *
 * @param disabilita persone con disabilità
 * @param paesiTerzi cittadini di paesi terzi
 * @param stranieriMinoranze stranieri e minoranze
 * @param senzaDimora persone senza dimora
 */
public record DiCui(int disabilita, int paesiTerzi, int stranieriMinoranze, int senzaDimora) {}
