package it.unina.picus.rendicontazione.dominio;

import java.util.Optional;
import java.util.UUID;

/** Anagrafica degli operatori come la registra il Banco in PICUS, letta al momento della richiesta. */
public interface AnagraficheOperatori {

    /**
     * @param operatoreId account dell'operatore
     * @return nome, cognome e codice fiscale registrati; vuoto se l'account non è un operatore
     * @throws UtenzeNonDisponibiliException se Utenze non risponde
     */
    Optional<Anagrafica> anagrafica(UUID operatoreId);
}
