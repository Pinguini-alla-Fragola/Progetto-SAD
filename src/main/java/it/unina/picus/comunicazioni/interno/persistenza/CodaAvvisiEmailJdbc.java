package it.unina.picus.comunicazioni.interno.persistenza;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail;
import it.unina.picus.comunicazioni.interno.dominio.EsitoAvvisoEmail;
import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.MotivoAvvisoEmail;
import it.unina.picus.comunicazioni.interno.dominio.StatoAvvisoEmail;

/**
 * Coda degli avvisi email su PostgreSQL, con SQL esplicito: la prenotazione usa {@code for update skip locked}, così
 * più istanze dell'applicazione non spediscono lo stesso avviso, e il lavoro periodico non passa da Hibernate.
 */
@Repository
class CodaAvvisiEmailJdbc implements CodaAvvisiEmail {

    private final JdbcClient jdbc;

    CodaAvvisiEmailJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Un avviso per ogni destinatario, con una sola istruzione; il codice del pulsante lo genera il database. I
     * destinatari arrivano dal chiamante: questa classe non legge la tabella dei destinatari.
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void accoda(UUID comunicazioneId, Set<UUID> destinatari, Instant istante) {
        if (destinatari.isEmpty()) {
            return;
        }
        jdbc.sql("""
                insert into comunicazioni_avvisi_email
                    (comunicazione_id, destinatario_id, disponibile_dal, aggiornato_il)
                select :comunicazione, destinatario, :istante, :istante
                  from unnest(array[:destinatari]) destinatario
                """)
                .param("istante", istante(istante), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("comunicazione", comunicazioneId)
                .param("destinatari", destinatari)
                .update();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int rimettiInCodaNonConfermati(UUID comunicazioneId, Set<UUID> destinatari, Instant istante) {
        if (destinatari.isEmpty()) {
            return 0;
        }
        return jdbc.sql("""
                update comunicazioni_avvisi_email
                   set stato = 'IN_CODA', tentativi = 0, disponibile_dal = :istante, prenotazione_id = null,
                       aggiornato_il = :istante, motivo = 'SOLLECITO'
                 where comunicazione_id = :comunicazione and stato <> 'IN_CODA'
                   and destinatario_id in (:destinatari)
                """)
                .param("istante", istante(istante), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("comunicazione", comunicazioneId)
                .param("destinatari", destinatari)
                .update();
    }

    /** La riserva e la lettura della comunicazione sono una sola istruzione: l'aggiornamento restituisce la riga. */
    @Override
    @Transactional
    public List<AvvisoPrenotato> prenota(Instant ora, Instant fineRiserva, int massimoTentativi, int quanti) {
        return jdbc.sql("""
                with riservato as (
                    update comunicazioni_avvisi_email a
                       set tentativi = a.tentativi + 1, prenotazione_id = gen_random_uuid(),
                           disponibile_dal = :fineRiserva, aggiornato_il = :ora
                     where (a.comunicazione_id, a.destinatario_id) in (
                            select d.comunicazione_id, d.destinatario_id
                              from comunicazioni_avvisi_email d
                             where d.stato = 'IN_CODA' and d.disponibile_dal <= :ora and d.tentativi < :massimo
                             order by d.disponibile_dal, d.comunicazione_id, d.destinatario_id
                             fetch first :quanti rows only
                               for update skip locked)
                    returning a.prenotazione_id, a.comunicazione_id, a.destinatario_id, a.tentativi, a.motivo,
                              a.codice_link)
                select r.prenotazione_id, r.comunicazione_id, r.destinatario_id, r.tentativi, r.motivo, c.genere,
                       c.inviata_il, r.codice_link
                  from riservato r
                  join comunicazioni c on c.id = r.comunicazione_id
                """)
                .param("ora", istante(ora), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("fineRiserva", istante(fineRiserva), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("massimo", massimoTentativi)
                .param("quanti", quanti)
                .query((riga, numero) -> new AvvisoPrenotato(riga.getObject("prenotazione_id", UUID.class),
                        riga.getObject("comunicazione_id", UUID.class), riga.getObject("destinatario_id", UUID.class),
                        riga.getInt("tentativi"), GenereComunicazione.valueOf(riga.getString("genere")),
                        riga.getObject("inviata_il", OffsetDateTime.class).toInstant(),
                        MotivoAvvisoEmail.valueOf(riga.getString("motivo")), riga.getString("codice_link")))
                .list();
    }

    @Override
    @Transactional
    public int chiudiEsauriti(Instant ora, int massimoTentativi) {
        return jdbc.sql("""
                update comunicazioni_avvisi_email
                   set stato = 'NON_RIUSCITO', disponibile_dal = null, prenotazione_id = null, aggiornato_il = :ora
                 where stato = 'IN_CODA' and disponibile_dal <= :ora and tentativi >= :massimo
                """)
                .param("ora", istante(ora), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("massimo", massimoTentativi)
                .update();
    }

    @Override
    @Transactional
    public boolean registraEsito(AvvisoPrenotato avviso, EsitoAvvisoEmail esito, Instant ora) {
        return jdbc.sql("""
                update comunicazioni_avvisi_email
                   set stato = :stato, disponibile_dal = :prossimo, prenotazione_id = null, aggiornato_il = :ora,
                       prima_consegna_il = case when :stato = 'INVIATO'
                                                then coalesce(prima_consegna_il, :ora) else prima_consegna_il end,
                       link_consegnato = link_consegnato or :stato = 'INVIATO'
                 where comunicazione_id = :comunicazione and destinatario_id = :destinatario
                   and prenotazione_id = :prenotazione and stato = 'IN_CODA'
                """)
                .param("stato", esito.stato().name())
                .param("prossimo", istante(esito.prossimoTentativo()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("ora", istante(ora), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("comunicazione", avviso.comunicazioneId())
                .param("destinatario", avviso.destinatarioId())
                .param("prenotazione", avviso.prenotazioneId())
                .update() == 1;
    }

    @Override
    @Transactional
    public boolean registraClic(UUID comunicazioneId, UUID destinatarioId, String codice, Instant ora) {
        return jdbc.sql("""
                update comunicazioni_avvisi_email set primo_clic_il = :ora, link_consegnato = true
                 where comunicazione_id = :comunicazione and destinatario_id = :destinatario
                   and codice_link = :codice and primo_clic_il is null
                """)
                .param("ora", istante(ora), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("comunicazione", comunicazioneId)
                .param("destinatario", destinatarioId)
                .param("codice", codice)
                .update() == 1;
    }

    /** Il join esterno distingue una comunicazione senza avvisi da un identificativo assente, con una query sola. */
    @Override
    @Transactional(readOnly = true)
    public Optional<List<AvvisoDestinatario>> avvisi(UUID comunicazioneId) {
        List<Optional<AvvisoDestinatario>> righe = jdbc.sql("""
                select a.destinatario_id, a.stato, a.tentativi, a.aggiornato_il
                  from comunicazioni c
                  left join comunicazioni_avvisi_email a on a.comunicazione_id = c.id
                 where c.id = :comunicazione
                """)
                .param("comunicazione", comunicazioneId)
                .query((riga, numero) -> avviso(riga))
                .list();
        if (righe.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(righe.stream().flatMap(Optional::stream).toList());
    }

    @Override
    @Transactional
    public int rimettiInCoda(UUID comunicazioneId, Instant ora) {
        return jdbc.sql("""
                update comunicazioni_avvisi_email
                   set stato = 'IN_CODA', tentativi = 0, disponibile_dal = :ora, prenotazione_id = null,
                       aggiornato_il = :ora
                 where comunicazione_id = :comunicazione and stato = 'NON_RIUSCITO'
                """)
                .param("ora", istante(ora), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("comunicazione", comunicazioneId)
                .update();
    }

    private static Optional<AvvisoDestinatario> avviso(ResultSet riga) throws SQLException {
        UUID destinatario = riga.getObject("destinatario_id", UUID.class);
        if (destinatario == null) {
            return Optional.empty();
        }
        return Optional.of(new AvvisoDestinatario(destinatario, StatoAvvisoEmail.valueOf(riga.getString("stato")),
                riga.getInt("tentativi"), riga.getObject("aggiornato_il", OffsetDateTime.class).toInstant()));
    }

    /** Il driver di PostgreSQL legge gli istanti come {@link OffsetDateTime}. */
    private static OffsetDateTime istante(Instant istante) {
        return istante == null ? null : istante.atOffset(ZoneOffset.UTC);
    }
}
