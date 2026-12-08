package it.unina.picus.monitoraggio.interno.applicazione;

import java.util.List;

import it.unina.picus.monitoraggio.interno.dominio.SchedaSintesi;
import it.unina.picus.shared.Pagina;

/**
 * Schede inviate da un account.
 *
 * @param schede una pagina delle schede, dalla più recente
 * @param anni anni con almeno una scheda, dal più recente, per il filtro
 * @param rettifica se le schede inviate si possono rettificare ora
 */
public record StoricoSchede(Pagina<SchedaSintesi> schede, List<Integer> anni, DisponibilitaRettifica rettifica) {

    /** Copia gli anni in un elenco immutabile. */
    public StoricoSchede {
        anni = List.copyOf(anni);
    }
}
