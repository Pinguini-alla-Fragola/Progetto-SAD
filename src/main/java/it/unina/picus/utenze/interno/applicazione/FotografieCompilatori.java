package it.unina.picus.utenze.interno.applicazione;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import it.unina.picus.shared.eventi.OutboxEventi;
import it.unina.picus.shared.eventi.OutboxEventi.SequenzaPerChiave;
import it.unina.picus.shared.eventi.TipoEvento;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Fotografie degli account OPT e operatore come le replicano i servizi che ricevono le schede: ruolo, stato, nome
 * visualizzato e riferimento del profilo, con la sequenza dell'ultimo evento {@code AccountAggiornato} dell'account.
 * Nome e riferimento sono gli stessi di {@code NomiAccountApi.nominativi}: codice struttura per una OPT, tipologia per
 * un operatore.
 */
@Component
public class FotografieCompilatori {

    /** Evento con la fotografia completa di un account dopo ogni cambio di stato, nome o riferimento. */
    public static final TipoEvento ACCOUNT_AGGIORNATO = new TipoEvento("utenze", "AccountAggiornato");

    /** Ruoli degli account che compilano le schede. */
    static final Set<RuoloUtente> RUOLI = Set.of(RuoloUtente.OPT, RuoloUtente.OPERATORE);

    private static final String FOTOGRAFIA = """
            select a.id, a.ruolo, a.stato, a.nome, coalesce(po.codice_struttura, pr.tipologia) as riferimento
              from utenze_account a
              left join utenze_profili_opt po on po.account_id = a.id
              left join utenze_profili_operatore pr on pr.account_id = a.id
             where a.ruolo in ('OPT', 'OPERATORE')
            """;

    private final JdbcClient jdbc;
    private final OutboxEventi outbox;

    FotografieCompilatori(JdbcClient jdbc, OutboxEventi outbox) {
        this.jdbc = jdbc;
        this.outbox = outbox;
    }

    /**
     * Fotografie degli account indicati, senza sequenza: la scrittura dell'evento le dà la propria.
     *
     * @param accountIds account da leggere
     * @return fotografie dei soli account OPT e operatore trovati, in ordine di identificativo
     */
    List<FotografiaCompilatore> senzaSequenza(Collection<UUID> accountIds) {
        if (accountIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql(FOTOGRAFIA + " and a.id in (:ids) order by a.id")
                .param("ids", accountIds)
                .query((riga, numero) -> new FotografiaCompilatore(riga.getObject("id", UUID.class),
                        riga.getString("ruolo"), riga.getString("stato"), riga.getString("nome"),
                        riga.getString("riferimento"), 0))
                .list();
    }

    /**
     * Una pagina di tutti gli account OPT e operatore, in qualsiasi stato, in ordine di creazione: un account nuovo
     * finisce in fondo e non sposta le pagine già lette. Ogni fotografia ha la sequenza del suo ultimo evento.
     *
     * @param pagina pagina da leggere, da 0
     * @param dimensione account per pagina
     * @return fotografie della pagina e numero totale di account
     */
    public PaginaFotografie pagina(int pagina, int dimensione) {
        long totale = jdbc.sql("select count(*) from utenze_account where ruolo in ('OPT', 'OPERATORE')")
                .query(Long.class).single();
        List<FotografiaCompilatore> righe = jdbc.sql(FOTOGRAFIA
                        + " order by a.creato_il, a.id offset :primo rows fetch next :quanti rows only")
                .param("primo", (long) pagina * dimensione)
                .param("quanti", dimensione)
                .query((riga, numero) -> new FotografiaCompilatore(riga.getObject("id", UUID.class),
                        riga.getString("ruolo"), riga.getString("stato"), riga.getString("nome"),
                        riga.getString("riferimento"), 0))
                .list();
        return new PaginaFotografie(conSequenze(righe), totale);
    }

    /**
     * Account attivi di un ruolo, come {@code UtenzeApi.elencoAccountAttivi}.
     *
     * @param ruolo OPT od operatore
     * @return identificativi in ordine
     */
    public List<UUID> attivi(RuoloUtente ruolo) {
        if (!RUOLI.contains(ruolo)) {
            throw new IllegalArgumentException("Ruolo senza schede: " + ruolo);
        }
        return jdbc.sql("select id from utenze_account where ruolo = :ruolo and stato = 'ATTIVO' order by id")
                .param("ruolo", ruolo.name())
                .query(UUID.class)
                .list();
    }

    /**
     * Ultima sequenza dell'outbox visibile a chi legge.
     *
     * @return sequenza di riferimento della lettura
     */
    public long sequenzaCorrente() {
        return outbox.ultimaSequenza();
    }

    private List<FotografiaCompilatore> conSequenze(List<FotografiaCompilatore> righe) {
        Map<String, Long> sequenze = outbox.ultimeSequenze(ACCOUNT_AGGIORNATO,
                        righe.stream().map(riga -> riga.accountId().toString()).toList()).stream()
                .collect(Collectors.toMap(SequenzaPerChiave::chiave, SequenzaPerChiave::sequenza));
        return righe.stream()
                .map(riga -> riga.conSequenza(sequenze.getOrDefault(riga.accountId().toString(), 0L)))
                .toList();
    }

    /**
     * Una pagina di fotografie.
     *
     * @param fotografie account della pagina
     * @param totale account OPT e operatore in tutto
     */
    public record PaginaFotografie(List<FotografiaCompilatore> fotografie, long totale) {
    }
}
