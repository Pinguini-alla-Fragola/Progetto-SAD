package it.unina.picus.utenze.interno.applicazione;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;

/** Porta verso la persistenza per l'anagrafica degli operatori, letta per il CSV del Banco. */
public interface ArchivioAnagraficaOperatori {

    /** @return anagrafiche degli operatori attivi e in attesa di attivazione, ordinate per cognome e nome */
    List<AnagraficaOperatore> esportabili();

    /**
     * Operatore registrato con il codice fiscale indicato, in qualsiasi stato.
     *
     * @param codiceFiscale codice fiscale in maiuscolo
     * @return anagrafica dell'operatore, vuota se nessuno lo usa
     */
    Optional<AnagraficaOperatore> perCodiceFiscale(String codiceFiscale);

    /**
     * Operatore registrato con l'email indicata, in qualsiasi stato: serve per chi non ha il codice fiscale, che un
     * tempo era facoltativo.
     *
     * @param email email di accesso in minuscolo
     * @return anagrafica dell'operatore, vuota se l'email non appartiene a un operatore
     */
    Optional<AnagraficaOperatore> perEmail(String email);

    /**
     * Dati di un operatore che il Banco ha inserito alla creazione: sono le colonne del CSV.
     *
     * @param nome nome
     * @param cognome cognome
     * @param codiceFiscale codice fiscale
     * @param email email di accesso
     * @param telefono telefono, {@code null} se non indicato
     * @param tipologia interno o esterno pagato dal Banco
     * @param comuneCodice codice canonico del comune scelto dal Banco
     * @param misure identificativi delle misure che può erogare
     * @param centroPicus vero se può erogare misure a distanza
     * @param revocato vero se l'account è revocato
     */
    record AnagraficaOperatore(String nome, String cognome, String codiceFiscale, String email, String telefono,
            TipoErogatore tipologia, String comuneCodice, Set<Long> misure, boolean centroPicus, boolean revocato) {

        public AnagraficaOperatore {
            misure = Set.copyOf(misure);
        }
    }
}
