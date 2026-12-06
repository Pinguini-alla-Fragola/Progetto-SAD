package it.unina.picus.utenze.api;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

/**
 * Dati anagrafici di un Operatore utili alla scheda trimestrale. Non espone sesso, email, telefono né altri dati del
 * profilo. La lettura è consentita al Banco e all'Operatore stesso.
 */
public interface AnagraficaOperatoreApi {

    /**
     * Legge i dati di nascita verificati di un Operatore.
     *
     * @param attore chi legge, ricavato dal server
     * @param operatoreId account personale dell'Operatore
     * @return i dati, oppure vuoto se per quell'Operatore data e luogo di nascita non sono ancora stati completati
     * @throws UtenzaNonTrovataException se l'Operatore non esiste
     */
    Optional<AnagraficaOperatore> anagraficaPerScheda(IdentitaAutenticata attore, UUID operatoreId);

    /**
     * Dati anagrafici utili alla scheda trimestrale.
     *
     * @param codiceFiscale codice fiscale verificato
     * @param dataNascita data di nascita
     * @param luogoNascita nome del comune o dello Stato di nascita
     * @param luogoNascitaCodice codice catastale del luogo
     * @param luogoEstero vero se il luogo è uno Stato estero
     */
    record AnagraficaOperatore(String codiceFiscale, LocalDate dataNascita, String luogoNascita,
            String luogoNascitaCodice, boolean luogoEstero) {}
}
