package it.unina.picus.monitoraggio.interno.dominio;

/**
 * Nuclei familiari del trimestre. Un nucleo può essere accompagnato sia ai servizi pubblici sia a quelli privati.
 *
 * @param incontrati nuclei incontrati
 * @param serviziPubblici nuclei accompagnati ai servizi pubblici
 * @param serviziPrivati nuclei accompagnati ai servizi privati
 */
public record Nuclei(Integer incontrati, Integer serviziPubblici, Integer serviziPrivati) {

    static final Nuclei VUOTI = new Nuclei(null, null, null);
}
