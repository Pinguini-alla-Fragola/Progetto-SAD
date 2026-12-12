package it.unina.picus.rendicontazione.applicazione;

import java.time.Instant;
import java.util.UUID;

import it.unina.picus.rendicontazione.dominio.SchedaInElenco;
import it.unina.picus.rendicontazione.dominio.SchedaSintesi;
import it.unina.picus.rendicontazione.dominio.TipologiaOperatore;

/**
 * Riga dell'elenco degli invii di un trimestre: un account che doveva inviare la scheda, con la scheda se l'ha inviata.
 *
 * @param accountId account dell'operatore o dell'OPT
 * @param nome nome dell'account
 * @param riferimento codice della struttura per le OPT, rapporto con il Banco per gli operatori; {@code null} se manca
 * @param omonimo se un altro account dello stesso ruolo ha lo stesso nome
 * @param scheda scheda inviata; {@code null} se manca
 * @param tipologia figura professionale dichiarata nella scheda dell'operatore; {@code null} per le OPT e se manca
 */
public record Invio(UUID accountId, String nome, String riferimento, boolean omonimo, SchedaSintesi scheda,
        TipologiaOperatore tipologia) {

    static Invio di(UUID accountId, String nome, String riferimento, boolean omonimo, SchedaInElenco scheda) {
        if (scheda == null) {
            return new Invio(accountId, nome, riferimento, omonimo, null, null);
        }
        return new Invio(accountId, nome, riferimento, omonimo, scheda.sintesi(), scheda.tipologia());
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
