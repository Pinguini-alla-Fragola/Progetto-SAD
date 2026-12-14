package it.unina.picus.monitoraggio.interno.dominio;

/**
 * Nuclei familiari del trimestre. Un nucleo può essere accompagnato sia ai servizi pubblici sia a quelli privati.
 *
 * @param incontrati nuclei incontrati
 * @param serviziPubblici nuclei accompagnati ai servizi pubblici
 * @param serviziPrivati nuclei accompagnati ai servizi privati
 */
public record Nuclei(int incontrati, int serviziPubblici, int serviziPrivati) {}
