package it.unina.picus.comunicazioni.interno.integrazioni;

import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail.AvvisoPrenotato;
import it.unina.picus.comunicazioni.interno.dominio.PostaAvvisi;
import it.unina.picus.utenze.api.RecapitiAccountApi.Recapito;

/**
 * Usata quando non c'è un server di posta, come nella demo e nei test: nessuna email parte e l'avviso risulta
 * {@link EsitoSpedizione#SIMULATA}, così il Banco non lo scambia per un avviso spedito.
 */
final class PostaAvvisiSimulata implements PostaAvvisi {

    @Override
    public EsitoSpedizione spedisci(Recapito destinatario, AvvisoPrenotato avviso) {
        return EsitoSpedizione.SIMULATA;
    }
}
