package it.unina.picus.rendicontazione.persistenza;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import it.unina.picus.rendicontazione.dominio.Completezza;
import it.unina.picus.rendicontazione.dominio.CompletezzeTrimestri;
import it.unina.picus.rendicontazione.dominio.StatoCompletezza;
import it.unina.picus.rendicontazione.dominio.Trimestre;

/**
 * Completezza dei trimestri in {@code completezza_trimestri} (V2). Il blocco della riga sostituisce il blocco
 * consultivo del trimestre che il monolite prendeva a ogni invio.
 */
@Repository
class CompletezzeTrimestriJdbc implements CompletezzeTrimestri {

    private static final String COLONNE = "anno, trimestre, stato, attesi, ricevuti, progressivo, verificato_il";
    private static final String PIU_RECENTI_PRIMA = " order by anno desc, trimestre desc";

    private final JdbcTemplate jdbc;

    CompletezzeTrimestriJdbc(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Completezza blocca(Trimestre trimestre) {
        jdbc.update("insert into completezza_trimestri (anno, trimestre, stato, attesi, ricevuti, progressivo)"
                + " values (?, ?, 'INCOMPLETO', 0, 0, 0) on conflict (anno, trimestre) do nothing",
                trimestre.anno(), trimestre.numero());
        return jdbc.queryForObject("select " + COLONNE + " from completezza_trimestri"
                + " where anno = ? and trimestre = ? for update", CompletezzeTrimestriJdbc::completezza,
                trimestre.anno(), trimestre.numero());
    }

    @Override
    public void salva(Completezza completezza) {
        jdbc.update("update completezza_trimestri set stato = ?, attesi = ?, ricevuti = ?, progressivo = ?,"
                + " verificato_il = ? where anno = ? and trimestre = ?", completezza.stato().name(),
                completezza.attesi(), completezza.ricevuti(), completezza.progressivo(),
                completezza.verificatoIl() == null ? null : Timestamp.from(completezza.verificatoIl()),
                completezza.trimestre().anno(), completezza.trimestre().numero());
    }

    @Override
    public Optional<Completezza> di(Trimestre trimestre) {
        return jdbc.query("select " + COLONNE + " from completezza_trimestri where anno = ? and trimestre = ?",
                CompletezzeTrimestriJdbc::completezza, trimestre.anno(), trimestre.numero()).stream().findFirst();
    }

    @Override
    public List<Trimestre> registrati() {
        return jdbc.query("select anno, trimestre from completezza_trimestri" + PIU_RECENTI_PRIMA,
                (riga, numero) -> new Trimestre(riga.getInt("anno"), riga.getInt("trimestre")));
    }

    @Override
    public List<Trimestre> inAttesa() {
        return jdbc.query("select anno, trimestre from completezza_trimestri where stato = 'IN_ATTESA_DI_VERIFICA'"
                + PIU_RECENTI_PRIMA, (riga, numero) -> new Trimestre(riga.getInt("anno"), riga.getInt("trimestre")));
    }

    private static Completezza completezza(ResultSet riga, int numero) throws SQLException {
        Timestamp verificato = riga.getTimestamp("verificato_il");
        return new Completezza(new Trimestre(riga.getInt("anno"), riga.getInt("trimestre")),
                StatoCompletezza.valueOf(riga.getString("stato")), riga.getInt("attesi"), riga.getInt("ricevuti"),
                riga.getInt("progressivo"), verificato == null ? null : verificato.toInstant());
    }
}
