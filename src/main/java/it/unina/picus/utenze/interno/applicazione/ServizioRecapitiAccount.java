package it.unina.picus.utenze.interno.applicazione;

import java.util.Optional;
import java.util.UUID;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.api.RecapitiAccountApi;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;

/**
 * Legge il recapito di un account attivo con una sola query sulle colonne che servono, senza caricare l'account
 * nel contesto di persistenza: la chiamano i lavori periodici degli altri moduli, uno per avviso.
 */
@Service
@Profile("!skeleton")
class ServizioRecapitiAccount implements RecapitiAccountApi {

    private final JdbcClient jdbc;

    ServizioRecapitiAccount(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Recapito> recapitoAttivo(UUID accountId) {
        // Per un'OPT con l'email del referente gli avvisi vanno al referente, non all'email di accesso.
        return jdbc.sql("""
                        select coalesce(po.referente_email, a.email) as email, a.nome
                        from utenze_account a
                        left join utenze_profili_opt po on po.account_id = a.id
                        where a.id = :id and a.stato = :stato
                        """)
                .param("id", accountId)
                .param("stato", StatoUtenza.ATTIVO.name())
                .query((riga, numero) -> new Recapito(riga.getString("email"), riga.getString("nome")))
                .optional();
    }
}
