package it.unina.picus.rendicontazioneremota.interno.persistenza;

import java.time.Instant;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import it.unina.picus.rendicontazioneremota.interno.dominio.MessaggiRicevuti;

/**
 * Messaggi elaborati nella tabella {@code rendicontazione_messaggi_ricevuti} (V84). L'inserimento con
 * {@code on conflict do nothing} è atomico: due consegne dello stesso messaggio su thread diversi ne elaborano una.
 */
@Repository
class MessaggiRicevutiJdbc implements MessaggiRicevuti {

    private final JdbcClient jdbc;

    MessaggiRicevutiJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean primaVolta(UUID idMessaggio, Instant istante) {
        return jdbc.sql("""
                insert into rendicontazione_messaggi_ricevuti (id, ricevuto_il) values (:id, :istante)
                on conflict do nothing
                """).param("id", idMessaggio).param("istante", java.sql.Timestamp.from(istante)).update() == 1;
    }

    @Override
    public int dimenticaPrimaDi(Instant limite) {
        return jdbc.sql("delete from rendicontazione_messaggi_ricevuti where ricevuto_il < :limite")
                .param("limite", java.sql.Timestamp.from(limite)).update();
    }
}
