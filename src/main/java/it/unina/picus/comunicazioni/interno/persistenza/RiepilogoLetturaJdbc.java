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
 *
 * <p>Il testo delle query è costante: ricerca, filtri e ordine arrivano tutti come parametri legati. Un filtro assente
 * vale {@code null} e la sua condizione è vera; i termini della ricerca sono un array, e ognuno deve comparire
 * nell'oggetto o nel testo. La ricerca usa la stessa regola degli altri elenchi ({@link RicercaTestuale}).</p>
 */
@Repository
class RiepilogoLetturaJdbc implements RiepilogoLettura {

    /** Condizioni comuni a pagina, totale e conteggi per genere; {@code :genere} è nullo per i conteggi. */
    private static final String FILTRO = """
             where not exists (
                     select 1 from unnest(cast(:termini as text[])) as termine
                      where regexp_replace(translate(normalize(lower(coalesce(c.titolo, '')), NFD), :sigmaFinale,
                                :sigma), :segniDiacritici, '', 'g') not like termine escape '!'
                        and regexp_replace(translate(normalize(lower(c.testo), NFD), :sigmaFinale, :sigma),
                                :segniDiacritici, '', 'g') not like termine escape '!')
               and (cast(:dal as timestamptz) is null
                    or (c.inviata_il >= cast(:dal as timestamptz) and c.inviata_il < cast(:al as timestamptz)))
               and (cast(:destinatari as varchar) is null or c.tipo_destinatari = cast(:destinatari as varchar))
               and (cast(:genere as varchar) is null or c.genere = cast(:genere as varchar))
            """;

    private static final String PAGINA = """
            with righe as (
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
            """ + FILTRO + """
            )
            select r.*, count(*) over () as totale
              from righe r
             order by case when :ordine = 'MENO_LETTE'
                           then r.confermate::numeric / nullif(r.persone, 0) end asc nulls last,
                      case when :ordine = 'MENO_APERTE_EMAIL'
                           then r.email_aperte::numeric / nullif(r.email_consegnate, 0) end asc nulls last,
                      r.inviata_il desc, r.id
             limit :quante offset :prima
            """;

    private static final String TOTALE = "select count(*) from comunicazioni c" + FILTRO;

    private static final String PER_GENERE = "select c.genere, count(*) as quante from comunicazioni c" + FILTRO
            + " group by c.genere";

    private static final String MESI = """
            select distinct to_char(inviata_il at time zone :fuso, 'YYYY-MM') as mese
              from comunicazioni order by mese desc
            """;

    private final JdbcClient jdbc;

    RiepilogoLetturaJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public Pagina<RigaLettura> leggi(FiltroLettura filtro, Paginazione paginazione) {
        List<RigaLettura> righe = new ArrayList<>();
        long[] totale = {0};
        jdbc.sql(PAGINA).params(parametri(filtro, filtro.genere()))
                .param("ordine", filtro.ordine().name())
                .param("quante", paginazione.dimensione())
                .param("prima", paginazione.primo())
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
        Map<String, Long> conteggi = new HashMap<>();
        jdbc.sql(PER_GENERE).params(parametri(filtro, null))
                .query((ResultSet riga) -> {
                    conteggi.put(riga.getString("genere"), riga.getLong("quante"));
                });
        return new ConteggiGenere(conteggi.getOrDefault(GenereComunicazione.COMUNICAZIONE.name(), 0L),
                conteggi.getOrDefault(GenereComunicazione.PROMEMORIA.name(), 0L));
    }

    @Override
    @Transactional(readOnly = true)
    public List<YearMonth> mesi() {
        return jdbc.sql(MESI)
                .param("fuso", OraDiRoma.FUSO.getId())
                .query((riga, numero) -> YearMonth.parse(riga.getString("mese")))
                .list();
    }

    private long conta(FiltroLettura filtro) {
        return jdbc.sql(TOTALE).params(parametri(filtro, filtro.genere())).query(Long.class).single();
    }

    /** Parametri del filtro: ogni valore dell'utente è legato, un filtro assente vale {@code null}. */
    private static Map<String, Object> parametri(FiltroLettura filtro, GenereComunicazione genere) {
        Map<String, Object> parametri = new HashMap<>(RicercaTestuale.parametriSenzaAccenti());
        parametri.put("termini", RicercaTestuale.termini(filtro.testo()).stream()
                .map(RicercaTestuale::modello).toArray(String[]::new));
        YearMonth mese = filtro.mese();
        parametri.put("dal", mese == null ? null : inizio(mese));
        parametri.put("al", mese == null ? null : inizio(mese.plusMonths(1)));
        parametri.put("destinatari", filtro.destinatari() == null ? null : filtro.destinatari().name());
        parametri.put("genere", genere == null ? null : genere.name());
        return parametri;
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
}
