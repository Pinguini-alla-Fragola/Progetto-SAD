package it.unina.picus.utenze.interno.applicazione;

import java.util.List;
import java.util.UUID;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.dominio.LuogoNascita;

/** Casi d'uso del Banco sull'anagrafica di nascita degli Operatori già esistenti e sul catalogo dei luoghi. */
public interface CompletamentoAnagraficaOperatori {

    /**
     * Completa i dati di un profilo storico, dopo aver verificato che siano coerenti con il suo codice fiscale. Il
     * sesso serve solo al controllo e non viene salvato.
     *
     * @param attore chi opera, ricavato dal server
     * @param operatoreId account personale dell'Operatore
     * @param richiesta nome, cognome, data, luogo e sesso dichiarati
     * @throws DatiOperatoreNonValidiException se i dati non sono coerenti o il profilo non ha un codice fiscale
     */
    void completa(IdentitaAutenticata attore, UUID operatoreId, RichiestaAnagrafica richiesta);

    /**
     * @param attore chi cerca, ricavato dal server
     * @param testo parte del nome
     * @return al più venti luoghi del catalogo
     */
    List<LuogoNascita> cercaLuoghi(IdentitaAutenticata attore, String testo);

    /** Dati dichiarati dal Banco, come arrivano dal modulo. */
    record RichiestaAnagrafica(String nome, String cognome, String dataNascita, String luogoNascitaCodice,
            String sesso) {}
}
