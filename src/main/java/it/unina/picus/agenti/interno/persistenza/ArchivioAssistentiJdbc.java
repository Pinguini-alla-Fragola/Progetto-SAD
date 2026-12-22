package it.unina.picus.agenti.interno.persistenza;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import it.unina.picus.agenti.interno.applicazione.ArchivioAssistenti;
import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.agenti.interno.dominio.Collegamento;
import it.unina.picus.agenti.interno.dominio.DominioAmmesso;
import it.unina.picus.agenti.interno.dominio.ImpostazioneConferma;
import it.unina.picus.agenti.interno.dominio.ImpostazioneRuolo;
import it.unina.picus.agenti.interno.dominio.ModalitaConferma;
import it.unina.picus.agenti.interno.dominio.TentativoCollegamento;
import it.unina.picus.utenze.api.RuoloUtente;

/** Persistenza JDBC degli assistenti AI, sulle tabelle delle migrazioni V90 e V94. */
@Repository
class ArchivioAssistentiJdbc implements ArchivioAssistenti {

    private static final String COLONNE_COLLEGAMENTO = """
            id, account_id, ruolo, versione_credenziali, client_id, client_nome, ambiti, creato_il, ultimo_uso_il,
            refresh_scade_il, revocato_il
            """;

    private final JdbcClient jdbc;

    ArchivioAssistentiJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<ImpostazioneRuolo> ruoli() {
        return jdbc.sql("""
                select ruolo, attivi, versione_record, aggiornata_il from agenti_ruoli
                order by case ruolo when 'BANCO' then 0 when 'OPT' then 1 else 2 end
                """)
                .query((rs, n) -> new ImpostazioneRuolo(RuoloUtente.valueOf(rs.getString("ruolo")),
                        rs.getBoolean("attivi"), rs.getLong("versione_record"), istante(rs, "aggiornata_il")))
                .list();
    }

    @Override
    public boolean aggiornaRuolo(RuoloUtente ruolo, boolean attivi, long versioneLetta, UUID autore,
            Instant istante) {
        return jdbc.sql("""
                update agenti_ruoli
                set attivi = :attivi, versione_record = versione_record + 1, aggiornata_il = :istante,
                    aggiornata_da = :autore
                where ruolo = :ruolo and versione_record = :versione
                """)
                .param("attivi", attivi)
                .param("istante", tempo(istante))
                .param("autore", autore)
                .param("ruolo", ruolo.name())
                .param("versione", versioneLetta)
                .update() == 1;
    }

    @Override
    public List<DominioAmmesso> domini() {
        return jdbc.sql("select host, nome, attivo, aggiunto_il from agenti_client_ammessi order by host")
                .query((rs, n) -> new DominioAmmesso(rs.getString("host"), rs.getString("nome"),
                        rs.getBoolean("attivo"), istante(rs, "aggiunto_il")))
                .list();
    }

    @Override
    public boolean aggiungiDominio(String host, String nome, UUID autore, Instant istante) {
        // xmax = 0 solo per la riga appena inserita: distingue l'inserimento dall'aggiornamento.
        return Boolean.TRUE.equals(jdbc.sql("""
                insert into agenti_client_ammessi (host, nome, attivo, aggiunto_il, aggiunto_da)
                values (:host, :nome, true, :istante, :autore)
                on conflict (host) do update
                    set attivo = true, nome = coalesce(agenti_client_ammessi.nome, excluded.nome)
                returning (xmax = 0) as nuovo
                """)
                .param("host", host)
                .param("nome", nome)
                .param("istante", tempo(istante))
                .param("autore", autore)
                .query(Boolean.class).single());
    }

    @Override
    public boolean impostaAttivo(String host, boolean attivo) {
        return jdbc.sql("update agenti_client_ammessi set attivo = :attivo where host = :host")
                .param("attivo", attivo).param("host", host).update() == 1;
    }

    @Override
    public boolean togliDominio(String host) {
        return jdbc.sql("delete from agenti_client_ammessi where host = :host").param("host", host).update() == 1;
    }

    @Override
    public void aggiungi(Collegamento collegamento, String impronta, Instant emessoIl) {
        jdbc.sql("""
                insert into agenti_collegamenti (id, account_id, ruolo, versione_credenziali, client_id, client_nome,
                    ambiti, refresh_impronta, refresh_emesso_il, refresh_scade_il, creato_il)
                values (:id, :account, :ruolo, :versione, :clientId, :clientNome, :ambiti, :impronta, :emesso,
                    :scade, :creato)
                """)
                .param("id", collegamento.id())
                .param("account", collegamento.accountId())
                .param("ruolo", collegamento.ruolo().name())
                .param("versione", collegamento.versioneCredenziali())
                .param("clientId", collegamento.clientId())
                .param("clientNome", collegamento.clientNome())
                .param("ambiti", ambiti(collegamento.ambiti()))
                .param("impronta", impronta)
                .param("emesso", tempo(emessoIl))
                .param("scade", tempo(collegamento.scadeIl()))
                .param("creato", tempo(collegamento.creatoIl()))
                .update();
    }

    @Override
    public boolean ruota(String id, String improntaAttuale, String nuovaImpronta, Instant emessoIl,
            Instant scadeIl) {
        return jdbc.sql("""
                update agenti_collegamenti
                set refresh_precedente = refresh_impronta, refresh_impronta = :nuova, refresh_emesso_il = :emesso,
                    refresh_scade_il = :scade
                where id = :id and refresh_impronta = :attuale and revocato_il is null
                """)
                .param("nuova", nuovaImpronta)
                .param("emesso", tempo(emessoIl))
                .param("scade", tempo(scadeIl))
                .param("id", id)
                .param("attuale", improntaAttuale)
                .update() == 1;
    }

    @Override
    public Optional<Collegamento> collegamento(String id) {
        return jdbc.sql("select " + COLONNE_COLLEGAMENTO + " from agenti_collegamenti where id = :id")
                .param("id", id).query(ArchivioAssistentiJdbc::collegamento).optional();
    }

    @Override
    public Optional<Collegamento> perRinnovo(String impronta) {
        return jdbc.sql("select " + COLONNE_COLLEGAMENTO + " from agenti_collegamenti where refresh_impronta = :i")
                .param("i", impronta).query(ArchivioAssistentiJdbc::collegamento).optional();
    }

    @Override
    public Optional<String> perRinnovoPrecedente(String impronta) {
        return jdbc.sql("select id from agenti_collegamenti where refresh_precedente = :i")
                .param("i", impronta).query(String.class).optional();
    }

    @Override
    public List<Collegamento> collegamentiDi(UUID accountId) {
        return jdbc.sql("select " + COLONNE_COLLEGAMENTO
                        + " from agenti_collegamenti where account_id = :account order by creato_il desc")
                .param("account", accountId).query(ArchivioAssistentiJdbc::collegamento).list();
    }

    @Override
    public List<String> revocaDelClient(UUID accountId, String clientId, Instant istante) {
        // Il blocco vale anche quando non c'è ancora una riga da bloccare, a differenza di «select ... for update».
        jdbc.sql("select 1 from pg_advisory_xact_lock(hashtextextended(:chiave, 0))")
                .param("chiave", "agenti_collegamenti:" + accountId + ":" + clientId).query(Integer.class).single();
        return jdbc.sql("""
                update agenti_collegamenti
                set revocato_il = :istante, refresh_impronta = null, refresh_precedente = null
                where account_id = :account and client_id = :clientId and revocato_il is null
                returning id
                """)
                .param("istante", tempo(istante)).param("account", accountId).param("clientId", clientId)
                .query(String.class).list();
    }

    @Override
    public boolean revoca(String id, Instant istante) {
        return jdbc.sql("""
                update agenti_collegamenti
                set revocato_il = :istante, refresh_impronta = null, refresh_precedente = null
                where id = :id and revocato_il is null
                """)
                .param("istante", tempo(istante)).param("id", id).update() == 1;
    }

    @Override
    public void segnaUso(String id, Instant istante) {
        jdbc.sql("update agenti_collegamenti set ultimo_uso_il = :istante where id = :id and revocato_il is null")
                .param("istante", tempo(istante)).param("id", id).update();
    }

    @Override
    public List<Collegamento> collegamentiAttivi(Instant adesso) {
        return jdbc.sql("select " + COLONNE_COLLEGAMENTO + """
                         from agenti_collegamenti
                        where revocato_il is null and (refresh_scade_il is null or refresh_scade_il > :adesso)
                        order by creato_il desc
                        """)
                .param("adesso", tempo(adesso)).query(ArchivioAssistentiJdbc::collegamento).list();
    }

    @Override
    public boolean registraTentativo(String host, String nome, UUID accountId, RuoloUtente ruolo,
            Instant istante) {
        return Boolean.TRUE.equals(jdbc.sql("""
                insert into agenti_tentativi (id, host, client_nome, account_id, ruolo, tentato_il)
                values (:id, :host, :nome, :account, :ruolo, :istante)
                on conflict (host, account_id) where deciso_il is null do update
                    set tentato_il = excluded.tentato_il, ruolo = excluded.ruolo,
                        client_nome = coalesce(excluded.client_nome, agenti_tentativi.client_nome)
                returning (xmax = 0) as nuovo
                """)
                .param("id", UUID.randomUUID())
                .param("host", host)
                .param("nome", nome)
                .param("account", accountId)
                .param("ruolo", ruolo.name())
                .param("istante", tempo(istante))
                .query(Boolean.class).single());
    }

    @Override
    public List<TentativoCollegamento> tentativi(int massimo) {
        return jdbc.sql("""
                select id, host, client_nome, account_id, ruolo, tentato_il from agenti_tentativi
                 where deciso_il is null order by tentato_il desc limit :massimo
                """)
                .param("massimo", massimo).query(ArchivioAssistentiJdbc::tentativo).list();
    }

    @Override
    public Optional<TentativoCollegamento> tentativo(UUID id) {
        return jdbc.sql("""
                select id, host, client_nome, account_id, ruolo, tentato_il from agenti_tentativi
                 where id = :id and deciso_il is null
                """)
                .param("id", id).query(ArchivioAssistentiJdbc::tentativo).optional();
    }

    @Override
    public boolean tentativoInSospeso(String host) {
        return jdbc.sql("select exists (select 1 from agenti_tentativi where host = :host and deciso_il is null)")
                .param("host", host).query(Boolean.class).single();
    }

    @Override
    public List<String> dominiInSospeso(UUID accountId) {
        return jdbc.sql("select host from agenti_tentativi where account_id = :account and deciso_il is null")
                .param("account", accountId).query(String.class).list();
    }

    @Override
    public void bloccaTentativi(UUID accountId) {
        jdbc.sql("select 1 from pg_advisory_xact_lock(hashtextextended(:chiave, 0))")
                .param("chiave", "agenti_tentativi:" + accountId).query(Integer.class).single();
    }

    @Override
    public int decidiTentativi(String host, Instant istante) {
        return jdbc.sql("update agenti_tentativi set deciso_il = :istante where host = :host and deciso_il is null")
                .param("istante", tempo(istante)).param("host", host).update();
    }

    @Override
    public int eliminaCollegamentiChiusiPrimaDi(Instant limite, int lotto) {
        return jdbc.sql("""
                delete from agenti_collegamenti where id in (
                    select id from agenti_collegamenti
                    where coalesce(revocato_il, refresh_scade_il) < :limite limit :lotto)
                """)
                .param("limite", tempo(limite)).param("lotto", lotto).update();
    }

    @Override
    public int eliminaTentativiDecisiPrimaDi(Instant limite, int lotto) {
        return jdbc.sql("""
                delete from agenti_tentativi where id in (
                    select id from agenti_tentativi where deciso_il < :limite limit :lotto)
                """)
                .param("limite", tempo(limite)).param("lotto", lotto).update();
    }

    @Override
    public ImpostazioneConferma conferma() {
        return jdbc.sql("select conferma, versione_record, aggiornata_il from agenti_impostazioni where id = 1")
                .query((rs, n) -> new ImpostazioneConferma(ModalitaConferma.valueOf(rs.getString("conferma")),
                        rs.getLong("versione_record"), istante(rs, "aggiornata_il")))
                .single();
    }

    @Override
    public boolean aggiornaConferma(ModalitaConferma modalita, long versioneLetta, UUID autore, Instant istante) {
        return jdbc.sql("""
                update agenti_impostazioni
                set conferma = :conferma, versione_record = versione_record + 1, aggiornata_il = :istante,
                    aggiornata_da = :autore
                where id = 1 and versione_record = :versione
                """)
                .param("conferma", modalita.name())
                .param("istante", tempo(istante))
                .param("autore", autore)
                .param("versione", versioneLetta)
                .update() == 1;
    }

    private static TentativoCollegamento tentativo(ResultSet rs, int riga) throws SQLException {
        return new TentativoCollegamento(rs.getObject("id", UUID.class), rs.getString("host"),
                rs.getString("client_nome"), rs.getObject("account_id", UUID.class),
                RuoloUtente.valueOf(rs.getString("ruolo")), istante(rs, "tentato_il"));
    }

    private static Collegamento collegamento(ResultSet rs, int riga) throws SQLException {
        return new Collegamento(rs.getString("id"), rs.getObject("account_id", UUID.class),
                RuoloUtente.valueOf(rs.getString("ruolo")), rs.getLong("versione_credenziali"),
                rs.getString("client_id"), rs.getString("client_nome"), ambiti(rs.getString("ambiti")),
                istante(rs, "creato_il"), istante(rs, "ultimo_uso_il"), istante(rs, "refresh_scade_il"),
                istante(rs, "revocato_il"));
    }

    private static String ambiti(Set<Ambito> ambiti) {
        return ambiti.stream().map(Ambito::valore).sorted().collect(Collectors.joining(" "));
    }

    private static Set<Ambito> ambiti(String valori) {
        Set<Ambito> ambiti = EnumSet.noneOf(Ambito.class);
        Arrays.stream(valori.split(" ")).map(Ambito::da).flatMap(Optional::stream).forEach(ambiti::add);
        return ambiti;
    }

    private static Instant istante(ResultSet rs, String colonna) throws SQLException {
        OffsetDateTime valore = rs.getObject(colonna, OffsetDateTime.class);
        return valore == null ? null : valore.toInstant();
    }

    private static OffsetDateTime tempo(Instant istante) {
        return istante == null ? null : istante.atOffset(ZoneOffset.UTC);
    }
}
