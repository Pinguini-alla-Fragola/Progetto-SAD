package it.unina.picus.comunicazioni.interno.persistenza;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import it.unina.picus.comunicazioni.interno.dominio.CodaNotificheDispositivi;
import it.unina.picus.comunicazioni.interno.dominio.NotificaDaInviare;
import it.unina.picus.comunicazioni.interno.dominio.NotificaDaInviare.Dettagli;

/**
 * Coda delle notifiche da inviare ai dispositivi su PostgreSQL (V81): la colonna {@code da_inviare} della tabella
 * degli avvisi, letta dall'indice parziale delle sole righe ancora da inviare. La presa usa
 * {@code for update skip locked}, così più istanze dell'applicazione non inviano la stessa notifica.
 */
@Repository
class CodaNotificheDispositiviJdbc implements CodaNotificheDispositivi {

    private final JdbcClient jdbc;

    CodaNotificheDispositiviJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * La presa e la lettura sono una sola istruzione: l'aggiornamento restituisce le righe prese, con i dettagli
     * dell'avviso. Della comunicazione si leggono solo l'oggetto e il numero degli allegati, mai il testo.
     */
    @Override
    @Transactional
    public List<NotificaDaInviare> prendi(int quanti) {
        return jdbc.sql("""
                update comunicazioni_avvisi_operativi a set da_inviare = false
                  from (select id from comunicazioni_avvisi_operativi
                         where da_inviare
                         order by registrato_il, id
                         limit :quanti
                           for update skip locked) prese
                 where a.id = prese.id
                returning a.id, a.destinatario_id, a.tipo, a.registrato_il, a.letta_il, a.richiesta_id,
                          a.contatto_id, a.comunicazione_id, a.anno, a.trimestre, a.nome_misura, a.comune_codice,
                          a.appuntamento_il,
                          (select c.titolo from comunicazioni c where c.id = a.comunicazione_id) as oggetto,
                          (select count(*) from comunicazioni_allegati al
                            where al.comunicazione_id = a.comunicazione_id) as allegati
                """)
                .param("quanti", quanti)
                .query((riga, numero) -> notifica(riga))
                .list()
                .stream()
                .sorted(Comparator.comparing(NotificaDaInviare::registrataIl))
                .toList();
    }

    private static NotificaDaInviare notifica(ResultSet riga) throws SQLException {
        return new NotificaDaInviare(riga.getObject("id", UUID.class), riga.getObject("destinatario_id", UUID.class),
                TipoAvviso.valueOf(riga.getString("tipo")),
                riga.getObject("registrato_il", OffsetDateTime.class).toInstant(),
                riga.getObject("letta_il", OffsetDateTime.class) != null,
                riga.getObject("richiesta_id", UUID.class), riga.getObject("contatto_id", UUID.class),
                riga.getObject("comunicazione_id", UUID.class), riga.getObject("anno", Integer.class),
                riga.getObject("trimestre", Integer.class), dettagli(riga));
    }

    private static Dettagli dettagli(ResultSet riga) throws SQLException {
        OffsetDateTime appuntamento = riga.getObject("appuntamento_il", OffsetDateTime.class);
        return new Dettagli(riga.getString("nome_misura"), riga.getString("comune_codice"),
                appuntamento == null ? null : appuntamento.toInstant(), riga.getString("oggetto"),
                riga.getInt("allegati"));
    }
}
