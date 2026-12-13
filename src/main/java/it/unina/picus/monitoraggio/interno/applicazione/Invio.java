package it.unina.picus.monitoraggio.interno.applicazione;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import it.unina.picus.monitoraggio.interno.dominio.SchedaInElenco;
import it.unina.picus.monitoraggio.interno.dominio.SchedaSintesi;

/**
 * Riga dell'elenco degli invii di un trimestre: un account che doveva inviare la scheda, con la scheda se l'ha inviata.
 *
 * @param accountId account dell'operatore o dell'OPT
 * @param nome nome dell'account
 * @param riferimento codice della struttura per le OPT, rapporto con il Banco per gli operatori; {@code null} se manca
 * @param omonimo se un altro account dello stesso ruolo ha lo stesso nome
 * @param scheda scheda inviata; {@code null} se manca
 * @param figure nomi delle figure professionali dichiarate nella scheda dell'operatore; vuoti per le OPT e se la
 *        scheda manca
 */
public record Invio(UUID accountId, String nome, String riferimento, boolean omonimo, SchedaSintesi scheda,
        List<String> figure) {

    /**
     * @param accountId account dell'operatore o dell'OPT
     * @param nome nome dell'account
     * @param riferimento codice della struttura o rapporto con il Banco
     * @param omonimo se un altro account dello stesso ruolo ha lo stesso nome
     * @param scheda scheda inviata; {@code null} se manca
     * @param figure nomi delle figure dichiarate
     */
    public Invio {
        figure = List.copyOf(figure);
    }

    static Invio di(UUID accountId, String nome, String riferimento, boolean omonimo, SchedaInElenco scheda) {
        if (scheda == null) {
            return new Invio(accountId, nome, riferimento, omonimo, null, List.of());
        }
        return new Invio(accountId, nome, riferimento, omonimo, scheda.sintesi(), scheda.figure());
    }

    /** {@return l'ultimo momento in cui la scheda è cambiata, o {@code null} se manca} */
    Instant ultimaModifica() {
        if (scheda == null) {
            return null;
        }
        Instant rettificata = scheda.versione().rettificataIl();
        return rettificata == null ? scheda.inviataIl() : rettificata;
    }
}
