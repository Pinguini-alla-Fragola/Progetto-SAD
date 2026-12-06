package it.unina.picus.comunicazioni.interno.persistenza;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.Notifica;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioNotifiche;
import it.unina.picus.comunicazioni.interno.dominio.FiltroNotifiche;
import it.unina.picus.shared.Paginazione;

/**
 * Notifiche lette dalla tabella degli avvisi operativi con SQL esplicito. Ogni query è limitata al destinatario e ai
 * tipi notificabili: l'elenco scorre l'indice per destinatario e istante, i conteggi delle non lette l'indice parziale
 * delle notifiche senza lettura.
 */
@Repository
class ArchivioNotificheJdbc implements ArchivioNotifiche {

    private static final String COLONNE = """
            select id, tipo, registrato_il, letta_il, richiesta_id, contatto_id, comunicazione_id, anno, trimestre,
                   nome_misura, comune_codice
              from comunicazioni_avvisi_operativi
            """;
    private static final String DEL_DESTINATARIO = " where destinatario_id = :destinatario and tipo in (:tipi)";
    /** Condizione scritta nel testo e non come parametro, così il piano usa l'indice parziale delle non lette. */
    private static final String NON_LETTE = " and letta_il is null";
    private static final String ORDINE = " order by registrato_il desc, id desc limit :limite offset :primo";
    private static final String CONTEGGIO = "select count(*) from comunicazioni_avvisi_operativi";

    private static final String ELENCO = COLONNE + DEL_DESTINATARIO + ORDINE;
    private static final String ELENCO_NON_LETTE = COLONNE + DEL_DESTINATARIO + NON_LETTE + ORDINE;
    private static final String CONTA = CONTEGGIO + DEL_DESTINATARIO;
    private static final String CONTA_NON_LETTE = CONTEGGIO + DEL_DESTINATARIO + NON_LETTE;

    private final JdbcClient jdbc;

    ArchivioNotificheJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Notifica> elenco(UUID destinatarioId, FiltroNotifiche filtro, Paginazione pagina) {
        return condizioni(jdbc.sql(filtro.soloNonLette() ? ELENCO_NON_LETTE : ELENCO), destinatarioId, filtro)
                .param("limite", pagina.dimensione())
                .param("primo", pagina.primo())
                .query((riga, numero) -> notifica(riga))
                .list();
    }

    @Override
    @Transactional(readOnly = true)
    public long conta(UUID destinatarioId, FiltroNotifiche filtro) {
        return condizioni(jdbc.sql(filtro.soloNonLette() ? CONTA_NON_LETTE : CONTA), destinatarioId, filtro)
                .query(Long.class)
                .single();
    }

    @Override
    @Transactional
    public boolean segnaLetta(UUID destinatarioId, UUID notificaId, Instant istante) {
        return jdbc.sql("""
                update comunicazioni_avvisi_operativi set letta_il = coalesce(letta_il, :istante)
                 where id = :notifica and destinatario_id = :destinatario and tipo in (:tipi)
                """)
                .param("istante", istante(istante), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("notifica", notificaId)
                .param("destinatario", destinatarioId)
                .param("tipi", nomi(FiltroNotifiche.TUTTE))
                .update() == 1;
    }

    @Override
    @Transactional
    public int segnaTutteLette(UUID destinatarioId, FiltroNotifiche filtro, Instant fino, Instant istante) {
        return jdbc.sql("""
                update comunicazioni_avvisi_operativi set letta_il = :istante
                 where destinatario_id = :destinatario and tipo in (:tipi) and letta_il is null
                   and registrato_il <= :fino
                """)
                .param("istante", istante(istante), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("destinatario", destinatarioId)
                .param("tipi", nomi(filtro))
                .param("fino", istante(fino), Types.TIMESTAMP_WITH_TIMEZONE)
                .update();
    }

    private static JdbcClient.StatementSpec condizioni(JdbcClient.StatementSpec query, UUID destinatarioId,
            FiltroNotifiche filtro) {
        return query.param("destinatario", destinatarioId).param("tipi", nomi(filtro));
    }

    private static List<String> nomi(FiltroNotifiche filtro) {
        return filtro.tipi().stream().map(TipoAvviso::name).toList();
    }

    private static Notifica notifica(ResultSet riga) throws SQLException {
        TipoAvviso tipo = TipoAvviso.valueOf(riga.getString("tipo"));
        return new Notifica(riga.getObject("id", UUID.class), tipo, tipo.categoria().orElseThrow(),
                riga.getObject("registrato_il", OffsetDateTime.class).toInstant(),
                lettura(riga.getObject("letta_il", OffsetDateTime.class)),
                riga.getObject("richiesta_id", UUID.class), riga.getObject("contatto_id", UUID.class),
                riga.getObject("comunicazione_id", UUID.class), intero(riga, "anno"), intero(riga, "trimestre"),
                riga.getString("nome_misura"), riga.getString("comune_codice"));
    }

    private static Instant lettura(OffsetDateTime letta) {
        return letta == null ? null : letta.toInstant();
    }

    private static Integer intero(ResultSet riga, String colonna) throws SQLException {
        int valore = riga.getInt(colonna);
        return riga.wasNull() ? null : valore;
    }

    /** Il driver di PostgreSQL legge gli istanti come {@link OffsetDateTime}. */
    private static OffsetDateTime istante(Instant istante) {
        return istante.atOffset(ZoneOffset.UTC);
    }
}
