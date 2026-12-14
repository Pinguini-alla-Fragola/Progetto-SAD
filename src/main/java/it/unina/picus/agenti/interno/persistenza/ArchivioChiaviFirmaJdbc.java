package it.unina.picus.agenti.interno.persistenza;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import it.unina.picus.agenti.interno.applicazione.ArchivioChiaviFirma;

/** Chiavi di firma nella tabella {@code agenti_chiavi} (V94). */
@Repository
class ArchivioChiaviFirmaJdbc implements ArchivioChiaviFirma {

    private final JdbcClient jdbc;

    ArchivioChiaviFirmaJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<ChiaveSalvata> chiavi() {
        return jdbc.sql("select id, cifrata, creata_il from agenti_chiavi order by creata_il desc, id")
                .query((riga, n) -> new ChiaveSalvata(riga.getString("id"), riga.getString("cifrata"),
                        riga.getObject("creata_il", OffsetDateTime.class).toInstant()))
                .list();
    }

    @Override
    public void salva(ChiaveSalvata chiave) {
        jdbc.sql("insert into agenti_chiavi (id, cifrata, creata_il) values (:id, :cifrata, :creata)")
                .param("id", chiave.id()).param("cifrata", chiave.cifrata())
                .param("creata", OffsetDateTime.ofInstant(chiave.creataIl(), ZoneOffset.UTC)).update();
    }
}
