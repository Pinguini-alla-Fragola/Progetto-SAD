package it.unina.picus.utenze.api;

import java.util.Optional;
import java.util.UUID;

/** Legge l'anagrafica registrata di un operatore, per i moduli che la copiano nei propri documenti. */
public interface AnagraficheOperatoriApi {

    /**
     * Anagrafica registrata dell'operatore, con il nome diviso dal cognome.
     *
     * @param operatoreId account dell'operatore
     * @return nome, cognome e codice fiscale dell'operatore; vuoto se l'account non è un operatore
     */
    Optional<AnagraficaOperatore> anagrafica(UUID operatoreId);

    /**
     * Anagrafica di un operatore come la registra il Banco.
     *
     * @param nome nome
     * @param cognome cognome
     * @param codiceFiscale codice fiscale
     */
    record AnagraficaOperatore(String nome, String cognome, String codiceFiscale) {}
}
