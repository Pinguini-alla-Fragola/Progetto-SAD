package it.unina.picus.richieste.interno.applicazione;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Erogatori revocati le cui pratiche assegnate restano da annullare (#67). La riga si scrive nella
 * transazione della revoca e si toglie solo insieme all'annullamento, quindi sopravvive a un
 * tentativo fallito o a un arresto dell'applicazione dopo il commit della revoca.
 */
@Component
class CodaAnnullamentiRevoca {

    /** Attesa massima fra due tentativi, in minuti: le attese raddoppiano da 1 fino a questo valore. */
    static final int ATTESA_MASSIMA_MINUTI = 60;

    private final JdbcClient jdbc;

    CodaAnnullamentiRevoca(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Registra l'erogatore nella transazione della revoca.
     *
     * @param erogatoreId account revocato
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void accoda(UUID erogatoreId) {
        jdbc.sql("insert into richieste_annullamenti_revoca (erogatore_id) values (?) on conflict do nothing")
                .param(erogatoreId).update();
    }

    /**
     * Blocca la riga dell'erogatore fino al commit, saltandola se un altro tentativo la sta elaborando.
     *
     * @param erogatoreId account revocato
     * @return {@code true} se la riga esiste e ora è di questa transazione
     */
    @Transactional(propagation = Propagation.MANDATORY)
    boolean prenota(UUID erogatoreId) {
        return jdbc.sql("""
                select erogatore_id from richieste_annullamenti_revoca
                 where erogatore_id = ? for update skip locked
                """).param(erogatoreId).query((rs, numero) -> rs.getObject(1, UUID.class)).optional().isPresent();
    }

    /**
     * Toglie la riga nella stessa transazione che ha annullato le pratiche.
     *
     * @param erogatoreId account revocato
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void completa(UUID erogatoreId) {
        jdbc.sql("delete from richieste_annullamenti_revoca where erogatore_id = ?").param(erogatoreId).update();
    }

    /**
     * Conta il tentativo fallito e rimanda il successivo, con attesa doppia a ogni fallimento.
     *
     * @param erogatoreId account revocato
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void rinvia(UUID erogatoreId) {
        jdbc.sql("""
                update richieste_annullamenti_revoca
                   set tentativi = tentativi + 1,
                       disponibile_dal = current_timestamp
                           + least(power(2, least(tentativi, 6)), :massima) * interval '1 minute'
                 where erogatore_id = :erogatoreId
                """).param("massima", ATTESA_MASSIMA_MINUTI).param("erogatoreId", erogatoreId).update();
    }

    /**
     * Elenca gli erogatori il cui tentativo è dovuto, dal più vecchio.
     *
     * @param limite numero massimo di erogatori
     * @return erogatori da riprendere
     */
    @Transactional(readOnly = true)
    List<UUID> dovuti(int limite) {
        return jdbc.sql("""
                select erogatore_id from richieste_annullamenti_revoca
                 where disponibile_dal <= current_timestamp
                 order by disponibile_dal, erogatore_id
                 fetch first ? rows only
                """).param(limite).query((rs, numero) -> rs.getObject(1, UUID.class)).list();
    }
}
