package it.unina.picus.utenze.interno.applicazione;

import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.api.AnagraficheOperatoriApi;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.dominio.NomeCognome;

/**
 * Legge l'anagrafica di un operatore con una sola query: nome e cognome del profilo, oppure, per gli operatori senza
 * campi separati, il nome dell'account diviso con {@link NomeCognome}.
 */
@Service
class ServizioAnagraficheOperatori implements AnagraficheOperatoriApi {

    private final JdbcClient jdbc;

    ServizioAnagraficheOperatori(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AnagraficaOperatore> anagrafica(UUID operatoreId) {
        return jdbc.sql("""
                        select a.nome as nome_account, p.nome, p.cognome, p.codice_fiscale from utenze_account a
                        join utenze_profili_operatore p on p.account_id = a.id
                        where a.id = :id and a.ruolo = :ruolo
                        """)
                .param("id", operatoreId)
                .param("ruolo", RuoloUtente.OPERATORE.name())
                .query((riga, numero) -> riga.getString("nome") == null
                        ? dividi(riga.getString("nome_account"), riga.getString("codice_fiscale"))
                        : new AnagraficaOperatore(riga.getString("nome"), riga.getString("cognome"),
                                riga.getString("codice_fiscale")))
                .optional();
    }

    private static AnagraficaOperatore dividi(String nomeCompleto, String codiceFiscale) {
        NomeCognome nome = NomeCognome.dividi(nomeCompleto, codiceFiscale);
        return new AnagraficaOperatore(nome.nome(), nome.cognome(), codiceFiscale);
    }
}
