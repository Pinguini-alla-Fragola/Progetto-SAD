package it.unina.picus.comunicazioni.interno.integrazioni;

import java.util.Collections;
import java.util.List;

import it.unina.picus.comunicazioni.interno.dominio.PostaAvvisi;

/**
 * Usata quando non c'è un server di posta, come nella demo e nei test: nessuna email parte e l'avviso risulta
 * {@link EsitoSpedizione#SIMULATA}, così il Banco non lo scambia per un avviso spedito.
 */
final class PostaAvvisiSimulata implements PostaAvvisi {

    @Override
    public List<EsitoSpedizione> spedisci(List<Spedizione> spedizioni) {
        return Collections.nCopies(spedizioni.size(), EsitoSpedizione.SIMULATA);
    }
}
