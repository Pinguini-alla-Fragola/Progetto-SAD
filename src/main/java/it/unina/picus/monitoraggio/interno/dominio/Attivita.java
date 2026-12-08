package it.unina.picus.monitoraggio.interno.dominio;

/**
 * Numeri dell'attività del trimestre, uguali per operatori e OPT, raggruppati come nel modello del committente.
 *
 * @param nuclei nuclei familiari incontrati e accompagnati
 * @param destinatari destinatari finali per sesso
 * @param eta destinatari finali per fascia d'età
 * @param diCui destinatari finali con caratteristiche particolari
 */
public record Attivita(Nuclei nuclei, Destinatari destinatari, FasceEta eta, DiCui diCui) {

    static final Attivita VUOTA = new Attivita(Nuclei.VUOTI, Destinatari.VUOTI, FasceEta.VUOTE, DiCui.VUOTI);
}
