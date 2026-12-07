package it.unina.picus.registro.interno.persistenza;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import it.unina.picus.registro.interno.applicazione.ArchivioRegistro;
import it.unina.picus.registro.interno.dominio.EsitoOperazione;
import it.unina.picus.registro.interno.dominio.FiltroRegistro;
import it.unina.picus.registro.interno.dominio.VoceRegistro;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Registro delle operazioni su PostgreSQL con SQL esplicito: una voce è una sola {@code insert}, senza Hibernate. La
 * tabella non si aggiorna mai (un trigger lo impedisce, V55); le voci si eliminano solo alla scadenza.
 *
 * <p>Il testo delle query di ricerca è costante e i valori scelti dal Banco arrivano solo come parametri. Un criterio
 * assente vale {@code null} e rende vera la sua condizione: PostgreSQL elimina queste condizioni quando pianifica la
 * query con i valori ricevuti, quindi gli indici si usano come con una clausola costruita su misura.
 */
@Repository
class ArchivioRegistroJdbc implements ArchivioRegistro {

    private static final String CRITERI = """
             where (cast(:dal as timestamptz) is null or istante >= :dal)
               and (cast(:al as timestamptz) is null or istante < :al)
               and (cast(:operazioni as text[]) is null or operazione = any(cast(:operazioni as text[])))
               and (cast(:esiti as text[]) is null or esito = any(cast(:esiti as text[])))
               and (cast(:ruolo as text) is null or ruolo = :ruolo)
               and (cast(:account as uuid) is null or account_id = :account)
            """;
    private static final String CERCA =
            "select id, istante, operazione, esito, account_id, ruolo, indirizzo_ip, risorsa from registro_operazioni"
            + CRITERI + " order by istante desc, id desc offset :primo limit :dimensione";
    private static final String CONTA = "select count(*) from registro_operazioni" + CRITERI;

    private final JdbcClient jdbc;

    ArchivioRegistroJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void aggiungi(VoceRegistro voce) {
        jdbc.sql("""
                insert into registro_operazioni
                    (istante, operazione, esito, account_id, ruolo, indirizzo_ip, risorsa)
                values (:istante, :operazione, :esito, :account, :ruolo, :ip, :risorsa)
                """)
                .param("istante", istante(voce.istante()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("operazione", voce.operazione())
                .param("esito", voce.esito().name())
                .param("account", voce.accountId(), Types.OTHER)
                .param("ruolo", voce.ruolo() == null ? null : voce.ruolo().name(), Types.VARCHAR)
                .param("ip", voce.indirizzoIp(), Types.VARCHAR)
                .param("risorsa", voce.risorsa(), Types.VARCHAR)
                .update();
    }

    @Override
    public List<VoceArchiviata> cerca(FiltroRegistro filtro, Paginazione pagina) {
        return criteri(jdbc.sql(CERCA), filtro)
                .param("primo", pagina.primo())
                .param("dimensione", pagina.dimensione())
                .query(ArchivioRegistroJdbc::voce)
                .list();
    }

    @Override
    public long conta(FiltroRegistro filtro) {
        return criteri(jdbc.sql(CONTA), filtro).query(Long.class).single();
    }

    @Override
    public int eliminaPrimaDi(Instant limite, int lotto) {
        return jdbc.sql("""
                delete from registro_operazioni
                 where id in (select id from registro_operazioni
                               where istante < :limite
                               order by istante, id
                               limit :lotto)
                """)
                .param("limite", istante(limite), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("lotto", lotto)
                .update();
    }

    private static VoceArchiviata voce(ResultSet riga, int numero) throws SQLException {
        String ruolo = riga.getString("ruolo");
        return new VoceArchiviata(riga.getLong("id"), new VoceRegistro(
                riga.getObject("istante", OffsetDateTime.class).toInstant(),
                riga.getString("operazione"),
                EsitoOperazione.valueOf(riga.getString("esito")),
                riga.getObject("account_id", UUID.class),
                ruolo == null ? null : RuoloUtente.valueOf(ruolo),
                riga.getString("indirizzo_ip"),
                riga.getString("risorsa")));
    }

    private static OffsetDateTime istante(Instant istante) {
        return istante.atOffset(ZoneOffset.UTC);
    }

    /** I criteri come parametri, ciascuno con il proprio tipo anche quando vale {@code null}. */
    private static JdbcClient.StatementSpec criteri(JdbcClient.StatementSpec istruzione, FiltroRegistro filtro) {
        return istruzione
                .param("dal", filtro.dal() == null ? null : istante(filtro.dal()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("al", filtro.al() == null ? null : istante(filtro.al()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("operazioni", testi(filtro.operazioni(), Function.identity()), Types.ARRAY)
                .param("esiti", testi(filtro.esiti(), EsitoOperazione::name), Types.ARRAY)
                .param("ruolo", filtro.ruolo() == null ? null : filtro.ruolo().name(), Types.VARCHAR)
                .param("account", filtro.accountId(), Types.OTHER);
    }

    private static <T> String[] testi(Set<T> valori, Function<T, String> testo) {
        return valori == null ? null : valori.stream().map(testo).sorted().toArray(String[]::new);
    }
}
