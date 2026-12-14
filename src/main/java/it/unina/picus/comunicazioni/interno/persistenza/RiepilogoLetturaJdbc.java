package it.unina.picus.comunicazioni.interno.persistenza;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoDestinatari;
import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.RiepilogoLettura;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.shared.RicercaTestuale;

/**
 * Lettura delle comunicazioni inviate su PostgreSQL, con SQL esplicito: conferme e aperture dall'email si contano nel
 * database con una sottoquery per comunicazione, sugli indici delle due tabelle, e la pagina arriva già ordinata.
 * La ricerca usa la stessa regola degli altri elenchi ({@link RicercaTestuale}).
 */
@Repository
class RiepilogoLetturaJdbc implements RiepilogoLettura {

    private static final String RIGHE = """
            select c.id, c.titolo, c.genere, c.inviata_il, c.tipo_destinatari,
                   (select count(*) from comunicazioni_destinatari d where d.comunicazione_id = c.id) as persone,
                   (select count(*) from comunicazioni_destinatari d
                     where d.comunicazione_id = c.id and d.confermata_il is not null) as confermate,
                   (select count(*) from comunicazioni_avvisi_email a
                     where a.comunicazione_id = c.id
                       and (a.prima_consegna_il is not null or a.primo_clic_il is not null)) as email_consegnate,
                   (select count(*) from comunicazioni_avvisi_email a
                     where a.comunicazione_id = c.id and a.primo_clic_il is not null) as email_aperte
              from comunicazioni c
            """;

    private static final Map<OrdineLettura, String> ORDINI = Map.of(
            OrdineLettura.RECENTI, "inviata_il desc, id",
            OrdineLettura.MENO_LETTE,
            "confermate::numeric / nullif(persone, 0) asc nulls last, inviata_il desc, id",
            OrdineLettura.MENO_APERTE_EMAIL,
            "email_aperte::numeric / nullif(email_consegnate, 0) asc nulls last, inviata_il desc, id");

    private final JdbcClient jdbc;

    RiepilogoLetturaJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public Pagina<RigaLettura> leggi(FiltroLettura filtro, Paginazione paginazione) {
        Condizioni condizioni = condizioni(filtro, true);
        List<RigaLettura> righe = new ArrayList<>();
        long[] totale = {0};
        JdbcClient.StatementSpec query = jdbc.sql("with righe as (" + RIGHE + condizioni.sql() + ") "
                + "select r.*, count(*) over () as totale from righe r order by " + ORDINI.get(filtro.ordine())
                + " limit :quante offset :prima");
        condizioni.parametri().forEach(query::param);
        query.param("quante", paginazione.dimensione()).param("prima", paginazione.primo())
                .query((ResultSet riga) -> {
                    righe.add(riga(riga));
                    totale[0] = riga.getLong("totale");
                });
        if (righe.isEmpty() && paginazione.pagina() > 0) {
            return Pagina.letta(righe, paginazione, () -> conta(filtro));
        }
        return Pagina.di(righe, paginazione, totale[0]);
    }

    @Override
    @Transactional(readOnly = true)
    public ConteggiGenere perGenere(FiltroLettura filtro) {
        Condizioni condizioni = condizioni(filtro, false);
        Map<String, Long> conteggi = new HashMap<>();
        JdbcClient.StatementSpec query = jdbc.sql("select c.genere, count(*) as quante from comunicazioni c"
                + condizioni.sql() + " group by c.genere");
        condizioni.parametri().forEach(query::param);
        query.query((ResultSet riga) -> {
            conteggi.put(riga.getString("genere"), riga.getLong("quante"));
        });
        return new ConteggiGenere(conteggi.getOrDefault(GenereComunicazione.COMUNICAZIONE.name(), 0L),
                conteggi.getOrDefault(GenereComunicazione.PROMEMORIA.name(), 0L));
    }

    @Override
    @Transactional(readOnly = true)
    public List<YearMonth> mesi() {
        return jdbc.sql("""
                select distinct to_char(inviata_il at time zone :fuso, 'YYYY-MM') as mese
                  from comunicazioni order by mese desc
                """)
                .param("fuso", OraDiRoma.FUSO.getId())
                .query((riga, numero) -> YearMonth.parse(riga.getString("mese")))
                .list();
    }

    private long conta(FiltroLettura filtro) {
        Condizioni condizioni = condizioni(filtro, true);
        JdbcClient.StatementSpec query = jdbc.sql("select count(*) from comunicazioni c" + condizioni.sql());
        condizioni.parametri().forEach(query::param);
        return query.query(Long.class).single();
    }

    /** Condizioni del filtro; il genere solo se richiesto. Ogni valore dell'utente arriva come parametro. */
    private static Condizioni condizioni(FiltroLettura filtro, boolean conGenere) {
        List<String> condizioni = new ArrayList<>();
        Map<String, Object> parametri = new HashMap<>();
        List<String> termini = RicercaTestuale.termini(filtro.testo());
        for (int i = 0; i < termini.size(); i++) {
            String parametro = "termine" + i;
            condizioni.add("(" + RicercaTestuale.contieneSql("coalesce(c.titolo, '')", parametro) + " or "
                    + RicercaTestuale.contieneSql("c.testo", parametro) + ")");
            parametri.put(parametro, RicercaTestuale.modello(termini.get(i)));
        }
        if (filtro.mese() != null) {
            condizioni.add("c.inviata_il >= :dal and c.inviata_il < :al");
            parametri.put("dal", inizio(filtro.mese()));
            parametri.put("al", inizio(filtro.mese().plusMonths(1)));
        }
        TipoDestinatari destinatari = filtro.destinatari();
        if (destinatari != null) {
            condizioni.add("c.tipo_destinatari = :destinatari");
            parametri.put("destinatari", destinatari.name());
        }
        if (conGenere && filtro.genere() != null) {
            condizioni.add("c.genere = :genere");
            parametri.put("genere", filtro.genere().name());
        }
        return new Condizioni(condizioni.isEmpty() ? "" : " where " + String.join(" and ", condizioni), parametri);
    }

    private static OffsetDateTime inizio(YearMonth mese) {
        return mese.atDay(1).atStartOfDay(OraDiRoma.FUSO).toOffsetDateTime().withOffsetSameInstant(ZoneOffset.UTC);
    }

    private static RigaLettura riga(ResultSet riga) throws SQLException {
        return new RigaLettura(riga.getObject("id", UUID.class), riga.getString("titolo"),
                GenereComunicazione.valueOf(riga.getString("genere")),
                riga.getObject("inviata_il", OffsetDateTime.class).toInstant(),
                TipoDestinatari.valueOf(riga.getString("tipo_destinatari")), riga.getInt("persone"),
                riga.getInt("confermate"), riga.getInt("email_consegnate"), riga.getInt("email_aperte"));
    }

    private record Condizioni(String sql, Map<String, Object> parametri) {}
}
