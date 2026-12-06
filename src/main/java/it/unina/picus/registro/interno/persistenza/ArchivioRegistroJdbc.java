package it.unina.picus.registro.interno.persistenza;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * tabella non si aggiorna mai (un trigger lo impedisce, V52); le voci si eliminano solo alla scadenza.
 *
 * <p>Le condizioni della ricerca sono frammenti scritti qui; i valori scelti dal Banco arrivano solo come parametri.
 */
@Repository
class ArchivioRegistroJdbc implements ArchivioRegistro {

    private static final String COLONNE =
            "select id, istante, operazione, esito, account_id, ruolo, indirizzo_ip, risorsa from registro_operazioni";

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
        Condizioni condizioni = new Condizioni(filtro);
        return condizioni.parametri(jdbc.sql(COLONNE + condizioni.clausola()
                        + " order by istante desc, id desc offset :primo limit :dimensione"))
                .param("primo", pagina.primo())
                .param("dimensione", pagina.dimensione())
                .query(ArchivioRegistroJdbc::voce)
                .list();
    }

    @Override
    public long conta(FiltroRegistro filtro) {
        Condizioni condizioni = new Condizioni(filtro);
        return condizioni.parametri(jdbc.sql("select count(*) from registro_operazioni" + condizioni.clausola()))
                .query(Long.class)
                .single();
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

    /** Clausola {@code where} con i soli criteri indicati e i relativi parametri. */
    private static final class Condizioni {

        private final List<String> clausole = new ArrayList<>();
        private final Map<String, Object> valori = new LinkedHashMap<>();

        Condizioni(FiltroRegistro filtro) {
            aggiungi(filtro.dal(), "istante >= :dal", "dal", ArchivioRegistroJdbc::istante);
            aggiungi(filtro.al(), "istante < :al", "al", ArchivioRegistroJdbc::istante);
            aggiungi(filtro.operazioni(), "operazione in (:operazioni)", "operazioni", List::copyOf);
            aggiungi(filtro.esiti(), "esito in (:esiti)", "esiti",
                    esiti -> esiti.stream().map(Enum::name).toList());
            aggiungi(filtro.ruolo(), "ruolo = :ruolo", "ruolo", Enum::name);
            aggiungi(filtro.accountId(), "account_id = :account", "account", account -> account);
        }

        private <T> void aggiungi(T criterio, String clausola, String parametro,
                Function<T, Object> valore) {
            if (criterio != null) {
                clausole.add(clausola);
                valori.put(parametro, valore.apply(criterio));
            }
        }

        String clausola() {
            return clausole.isEmpty() ? "" : " where " + String.join(" and ", clausole);
        }

        JdbcClient.StatementSpec parametri(JdbcClient.StatementSpec istruzione) {
            JdbcClient.StatementSpec conParametri = istruzione;
            for (Map.Entry<String, Object> valore : valori.entrySet()) {
                conParametri = valore.getValue() instanceof OffsetDateTime istante
                        ? conParametri.param(valore.getKey(), istante, Types.TIMESTAMP_WITH_TIMEZONE)
                        : conParametri.param(valore.getKey(), valore.getValue());
            }
            return conParametri;
        }
    }
}
