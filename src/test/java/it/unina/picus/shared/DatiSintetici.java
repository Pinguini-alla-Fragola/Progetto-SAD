package it.unina.picus.shared;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.LockSupport;

import javax.sql.DataSource;

import org.springframework.jdbc.core.JdbcTemplate;

import it.unina.picus.monitoraggio.interno.dominio.FigureDiProva;

/**
 * Fixture sintetiche scritte direttamente su PostgreSQL per i test di integrazione.
 *
 * <p>Usa solo dati inventati: nomi generici, email sul dominio riservato {@code picus.test} e
 * nessun identificativo di persone assistite. Le password non sono mai verificate nei test, che
 * simulano l'utente autenticato con l'UUID dell'account.</p>
 */
public final class DatiSintetici {

    /** Comune censito ma non adiacente ad alcun altro comune del catalogo. */
    public static final String COMUNE_LONTANO = "lontano";

    /**
     * Tabelle con i dati di riferimento scritti dalle migrazioni: {@link #svuota()} non le cancella, ma ne riporta le
     * colonne modificabili ai valori iniziali. Una migrazione che aggiunge dati di riferimento in una tabella nuova
     * deve aggiungerla qui.
     */
    static final Set<String> TABELLE_DI_RIFERIMENTO = Set.of(
            "agenti_ruoli",
            "catalogo_adiacenze",
            "catalogo_comuni",
            "catalogo_misure",
            "comunicazioni_impostazione_lettura",
            "comunicazioni_impostazioni_misurazione",
            "monitoraggio_elenco_figure",
            "monitoraggio_figure",
            "monitoraggio_finestre_rettifica",
            "richieste_impostazioni_privacy");

    private static final Duration ATTESA_QUIETE = Duration.ofSeconds(10);
    private static final Duration PASSO_QUIETE = Duration.ofMillis(2);
    private static final Map<DataSource, String[]> CANCELLAZIONI = new ConcurrentHashMap<>();

    private final JdbcTemplate jdbc;

    public DatiSintetici(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Riporta il database allo stato iniziale delle migrazioni, catalogo compreso.
     *
     * <p>Prima aspetta che i lavori in secondo piano ({@link LavoroSvegliabile}) abbiano finito il loro giro, così un
     * giro partito nel test precedente non scrive su tabelle già svuotate. Poi cancella le righe di tutte le tabelle
     * dello schema tranne {@code flyway_schema_history} e le {@linkplain #TABELLE_DI_RIFERIMENTO tabelle di
     * riferimento}: l'elenco si legge dal catalogo di PostgreSQL, quindi una tabella nuova è compresa senza toccare
     * questa classe. Le tabelle di riferimento tornano ai valori delle migrazioni.</p>
     *
     * <p>Agisce sull'intero database condiviso: usarla solo da classi annotate con
     * {@link IntegrazionePostgresql}, il cui lock JUnit impedisce che un'altra classe stia
     * preparando o leggendo dati nello stesso momento.</p>
     */
    public void svuota() {
        attendiQuiete();
        jdbc.batchUpdate(CANCELLAZIONI.computeIfAbsent(jdbc.getDataSource(), sorgente -> cancellazioni().toArray(String[]::new)));
        jdbc.batchUpdate(
                "update monitoraggio_finestre_rettifica set correzioni_abilitate = false, scadenza_correzioni = null,"
                        + " versione_record = 0",
                "update richieste_impostazioni_privacy set oscuramento_attivo = true, versione_record = 0,"
                        + " aggiornata_il = null, aggiornata_da = null",
                "update comunicazioni_impostazione_lettura set conferma_all_apertura = true, versione_record = 0,"
                        + " aggiornata_il = null, aggiornata_da = null",
                "update agenti_ruoli set attivi = false, versione_record = 0, aggiornata_il = null,"
                        + " aggiornata_da = null",
                "update catalogo_misure set attiva = true, erogabile_a_distanza = false",
                "update comunicazioni_impostazioni_misurazione set attiva = true, versione_record = 0,"
                        + " aggiornata_il = null, aggiornata_da = null",
                "delete from monitoraggio_figure where id not in ('" + FigureDiProva.ASSISTENTE_SOCIALE + "', '"
                        + FigureDiProva.PSICOLOGO + "', '" + FigureDiProva.MEDIATORE + "')",
                // Anche le tre del modello si eliminano: chi l'ha tolta in un test la ritrova nel successivo.
                "insert into monitoraggio_figure (id, nome, posizione, attiva) values"
                        + " ('" + FigureDiProva.ASSISTENTE_SOCIALE + "', 'Assistente sociale', 1, true),"
                        + " ('" + FigureDiProva.PSICOLOGO + "', 'Psicologo', 2, true),"
                        + " ('" + FigureDiProva.MEDIATORE + "', 'Mediatore socio culturale', 3, true)"
                        + " on conflict (id) do update set nome = excluded.nome, posizione = excluded.posizione,"
                        + " attiva = true",
                "update monitoraggio_elenco_figure set versione_record = 0");
        jdbc.update("""
                insert into catalogo_comuni (codice, nome) values (?, 'Comune lontano')
                on conflict (codice) do nothing
                """, COMUNE_LONTANO);
    }

    /**
     * Aspetta che nessun lavoro in secondo piano abbia un giro in corso, e fa fallire il test se non succede entro
     * {@link #ATTESA_QUIETE}: un giro che non finisce è un difetto da vedere, non da coprire.
     */
    public static void attendiQuiete() {
        long scadenza = System.nanoTime() + ATTESA_QUIETE.toNanos();
        while (!LavoroSvegliabile.nessunGiroInCorso()) {
            if (System.nanoTime() > scadenza) {
                throw new AssertionError("Lavori in secondo piano ancora in corso dopo " + ATTESA_QUIETE.toSeconds()
                        + " s: il test precedente ha lasciato un giro che non finisce");
            }
            LockSupport.parkNanos(PASSO_QUIETE.toNanos());
        }
    }

    /** Le delete delle tabelle dinamiche, dalle figlie alle madri delle chiavi esterne. */
    private List<String> cancellazioni() {
        List<String> tabelle = jdbc.queryForList("""
                select c.relname from pg_class c join pg_namespace n on n.oid = c.relnamespace
                where n.nspname = current_schema() and c.relkind in ('r', 'p') and c.relname <> 'flyway_schema_history'
                order by c.relname
                """, String.class);
        Map<String, Set<String>> figlie = new HashMap<>();
        jdbc.query("""
                select figlia.relname as figlia, madre.relname as madre from pg_constraint k
                join pg_class figlia on figlia.oid = k.conrelid
                join pg_class madre on madre.oid = k.confrelid
                join pg_namespace n on n.oid = figlia.relnamespace
                where k.contype = 'f' and n.nspname = current_schema() and figlia.oid <> madre.oid
                """, riga -> {
            figlie.computeIfAbsent(riga.getString("madre"), madre -> new HashSet<>()).add(riga.getString("figlia"));
        });
        List<String> ordine = new ArrayList<>();
        Set<String> visitate = new HashSet<>();
        for (String tabella : tabelle) {
            prima(tabella, figlie, visitate, ordine);
        }
        return ordine.stream()
                .filter(tabella -> !TABELLE_DI_RIFERIMENTO.contains(tabella))
                .map(tabella -> "delete from " + tabella)
                .toList();
    }

    /** Mette nell'ordine le tabelle figlie prima della madre. */
    private static void prima(String tabella, Map<String, Set<String>> figlie, Set<String> visitate,
            List<String> ordine) {
        if (!visitate.add(tabella)) {
            return;
        }
        for (String figlia : figlie.getOrDefault(tabella, Set.of())) {
            prima(figlia, figlie, visitate, ordine);
        }
        ordine.add(tabella);
    }

    public long misura(String codice) {
        return jdbc.queryForObject("select id from catalogo_misure where codice = ?", Long.class, codice);
    }

    public void abilitaADistanza(long misuraId) {
        jdbc.update("update catalogo_misure set erogabile_a_distanza = true where id = ?", misuraId);
    }

    public UUID banco(String nome) {
        return account(nome, "BANCO");
    }

    public UUID opt(String nome, String comune) {
        UUID id = account(nome, "OPT");
        jdbc.update("insert into utenze_profili_opt (account_id, codice_struttura, comune_codice) values (?, ?, ?)",
                id, "S-" + id.toString().replace("-", "").substring(0, 20), comune);
        return id;
    }

    /**
     * Un account attivo del ruolo, a Napoli: {@code BANCO}, {@code OPT} oppure {@code OPERATORE}, interno al Banco e
     * con la misura M01.
     */
    public UUID accountDelRuolo(String ruolo, String nome) {
        return switch (ruolo) {
            case "BANCO" -> banco(nome);
            case "OPT" -> opt(nome, "napoli");
            case "OPERATORE" -> operatore(nome, "INTERNO_BANCO", "napoli", false, misura("M01"));
            default -> throw new IllegalArgumentException("Ruolo sconosciuto: " + ruolo);
        };
    }

    /** Tema e aspetto dell'interfaccia salvati per l'account, in quest'ordine. */
    public List<String> temaEAspetto(UUID account) {
        return jdbc.queryForObject("select tema, aspetto from utenze_account where id = ?",
                (riga, n) -> List.of(riga.getString("tema"), riga.getString("aspetto")), account);
    }

    public void offerta(UUID opt, long misuraId) {
        jdbc.update("insert into catalogo_offerte_opt (opt_id, misura_id, attiva) values (?, ?, true)", opt, misuraId);
    }

    public void ritiraOfferta(UUID opt, long misuraId) {
        jdbc.update("update catalogo_offerte_opt set attiva = false where opt_id = ? and misura_id = ?", opt, misuraId);
    }

    /**
     * Crea un operatore attivo con le sole misure indicate nel profilo.
     *
     * @param tipologia {@code INTERNO_BANCO} o {@code ESTERNO_PAGATO_BANCO}
     */
    public UUID operatore(String nome, String tipologia, String comune, boolean centroPicus, long... misure) {
        UUID id = account(nome, "OPERATORE");
        jdbc.update("""
                insert into utenze_profili_operatore (account_id, tipologia, comune_codice, centro_picus)
                values (?, ?, ?, ?)
                """, id, tipologia, comune, centroPicus);
        for (long misura : misure) {
            jdbc.update("insert into utenze_operatori_misure (account_id, misura_id) values (?, ?)", id, misura);
        }
        return id;
    }

    /** Aggiunge al profilo dell'operatore i comuni in cui lavora oltre a quello del Banco. */
    public void comuniDiLavoro(UUID operatore, String... comuni) {
        for (String comune : comuni) {
            jdbc.update("insert into utenze_operatori_comuni (account_id, comune_codice) values (?, ?)",
                    operatore, comune);
        }
    }

    public void impostaStatoAccount(UUID account, String stato) {
        jdbc.update("update utenze_account set stato = ? where id = ?", stato, account);
    }

    /** Richiesta senza assegnazione né accordo, nello stato indicato. */
    public UUID richiesta(UUID titolare, long misuraId, String comune, String stato, Instant inviataIl) {
        return richiesta(UUID.randomUUID(), titolare, misuraId, comune, stato, inviataIl);
    }

    /** Richiesta senza assegnazione né accordo, nello stato indicato, con l'identificativo scelto dal test. */
    public UUID richiesta(UUID id, UUID titolare, long misuraId, String comune, String stato, Instant inviataIl) {
        jdbc.update("""
                insert into richieste (id, titolare_id, misura_id, comune_codice, tipo_destinatario,
                                       description, inviata_il, stato)
                values (?, ?, ?, ?, 'PERSONA', 'Descrizione sintetica riservata', ?, ?)
                """, id, titolare, misuraId, comune, Timestamp.from(inviataIl), stato);
        return id;
    }

    /**
     * Appuntamento in presenza già concordato con l'erogatore: entra nel carico se è
     * {@code CONFERMATA} con data futura.
     *
     * @param stato {@code CONFERMATA} oppure {@code ANNULLATA}
     */
    public UUID appuntamento(UUID titolare, long misuraId, UUID erogatore, Instant dataOra, String stato) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into richieste (id, titolare_id, misura_id, comune_codice, tipo_destinatario, inviata_il,
                                       stato, erogatore_id, erogatore_ambito, accordo_modalita, accordo_data_ora,
                                       accordo_luogo, accordo_nome_referente, accordo_cognome_referente,
                                       accordo_telefono_referente)
                values (?, ?, ?, 'napoli', 'PERSONA', ?, ?, ?, 'STESSO_COMUNE', 'IN_PRESENZA', ?,
                        'Sede di esempio', 'Nome', 'Cognome', '+39 000 0000000')
                """, id, titolare, misuraId, Timestamp.from(Instant.parse("2026-01-01T09:00:00Z")),
                stato, erogatore, Timestamp.from(dataOra));
        return id;
    }

    public String stato(UUID richiesta) {
        return jdbc.queryForObject("select stato from richieste where id = ?", String.class, richiesta);
    }

    public UUID erogatoreAssegnato(UUID richiesta) {
        return jdbc.queryForObject("select erogatore_id from richieste where id = ?", UUID.class, richiesta);
    }

    public String ambitoAssegnato(UUID richiesta) {
        return jdbc.queryForObject("select erogatore_ambito from richieste where id = ?", String.class, richiesta);
    }

    public int contatti(UUID richiesta) {
        return conta("select count(*) from richieste_contatti_disponibilita where richiesta_id = ?", richiesta);
    }

    public int contattiInAttesa(UUID richiesta) {
        return conta("select count(*) from richieste_contatti_disponibilita where richiesta_id = ? and esito = 'IN_ATTESA'",
                richiesta);
    }

    public String esitoContatto(UUID contatto) {
        return jdbc.queryForObject("select esito from richieste_contatti_disponibilita where id = ?", String.class,
                contatto);
    }

    /** Avvisi dei contatti della pratica: le notifiche sull'esito della pratica non sono legate a un contatto. */
    public int avvisi(UUID richiesta) {
        return conta("""
                select count(*) from comunicazioni_avvisi_operativi where richiesta_id = ? and contatto_id is not null
                """, richiesta);
    }

    /** Avvisi della pratica coerenti con il destinatario del contatto a cui si riferiscono. */
    public int avvisiCoerentiConIlContatto(UUID richiesta) {
        return conta("""
                select count(*) from comunicazioni_avvisi_operativi a
                join richieste_contatti_disponibilita c
                  on c.id = a.contatto_id and c.richiesta_id = a.richiesta_id and c.erogatore_id = a.destinatario_id
                where a.richiesta_id = ?
                """, richiesta);
    }

    private int conta(String sql, Object... parametri) {
        return jdbc.queryForObject(sql, Integer.class, parametri);
    }

    private UUID account(String nome, String ruolo) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, 'accesso-non-previsto-nei-test', ?, ?, 'ATTIVO')
                """, id, id + "@picus.test", nome, ruolo);
        return id;
    }
}
