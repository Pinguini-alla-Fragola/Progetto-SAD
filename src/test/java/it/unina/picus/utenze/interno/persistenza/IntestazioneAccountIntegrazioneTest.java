package it.unina.picus.utenze.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzaNonTrovataException;
import it.unina.picus.utenze.interno.applicazione.PreferenzeAccount;
import it.unina.picus.utenze.interno.applicazione.PreferenzeAccount.Intestazione;
import it.unina.picus.utenze.interno.dominio.AspettoInterfaccia;
import it.unina.picus.utenze.interno.dominio.TemaInterfaccia;
import it.unina.picus.utenze.interno.persistenza.AccountRepository.IntestazioneAccount;

/**
 * Test di integrazione della #381 sulla lettura della testata e sul salvataggio di tema e aspetto in PostgreSQL 17
 * (story #378, criteri 1 e 4; criterio di completamento 2 della #381).
 *
 * Si usano il repository e il servizio veri sullo schema creato dalle migrazioni. A differenza dei test di unità,
 * qui si verificano la query della testata (join con il profilo dell'OPT per la foto, solo per le OPT), il fatto che
 * l'aggiornamento tocchi una sola riga e solo quella dell'account indicato, la lettura di codici salvati che
 * l'elenco non prevede più e il comportamento con un account non più esistente. Il database si scrive direttamente
 * solo per preparare i dati e per osservare il risultato.
 */
@IntegrazionePostgresql
@Tag("task-381")
@DisplayName("#381 Testata e scelta dell'interfaccia su PostgreSQL")
class IntestazioneAccountIntegrazioneTest {

    @Autowired
    private AccountRepository repository;
    @Autowired
    private PreferenzeAccount preferenze;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private TransactionTemplate transazione;

    private DatiSintetici dati;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
    }

    @AfterEach
    void ripristina() {
        dati.svuota();
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(RuoloUtente.class)
    @DisplayName("Un account appena creato ha nome, ruolo, Pinguini alla Fragola chiaro e nessuna foto")
    void testataPredefinita(RuoloUtente ruolo) {
        UUID account = account(ruolo, "Account Prova");

        IntestazioneAccount letta = repository.findIntestazioneById(account).orElseThrow();

        assertThat(letta.getNome()).isEqualTo("Account Prova");
        assertThat(letta.getRuolo()).isEqualTo(ruolo);
        assertThat(letta.getTema()).isEqualTo(TemaInterfaccia.PINGUINI_ALLA_FRAGOLA);
        assertThat(letta.getAspetto()).isEqualTo(AspettoInterfaccia.CHIARO);
        assertThat(letta.getFotoVersione()).isNull();
    }

    @Test
    @DisplayName("La foto dell'OPT arriva nella testata con la sua versione")
    void fotoDellOpt() {
        UUID opt = dati.opt("OPT Aurora", "napoli");
        jdbc.update("update utenze_profili_opt set foto_versione = ? where account_id = ?", 1_733_000_000_123L, opt);

        assertThat(preferenze.intestazione(opt)).hasValueSatisfying(intestazione -> {
            assertThat(intestazione.fotoVersione()).isEqualTo(1_733_000_000_123L);
            assertThat(intestazione.iniziali()).isEqualTo("OA");
        });
    }

    @Test
    @DisplayName("Un account che non esiste non ha testata")
    void accountInesistente() {
        assertThat(repository.findIntestazioneById(UUID.randomUUID())).isEmpty();
        assertThat(preferenze.intestazione(UUID.randomUUID())).isEmpty();
    }

    @Test
    @DisplayName("Il servizio salva tema e aspetto insieme e la testata successiva li riporta")
    void salvaELegge() {
        UUID banco = dati.banco("Banco Napoli");

        preferenze.scegliInterfaccia(banco, TemaInterfaccia.BANCO_ALIMENTARE, AspettoInterfaccia.AUTOMATICO);

        assertThat(preferenze.intestazione(banco)).contains(new Intestazione(banco, "Banco Napoli", RuoloUtente.BANCO,
            TemaInterfaccia.BANCO_ALIMENTARE, AspettoInterfaccia.AUTOMATICO, null));
        assertThat(scelta(banco)).containsExactly("BANCO_ALIMENTARE", "AUTOMATICO");
    }

    @Test
    @DisplayName("L'aggiornamento cambia una sola riga, quella dell'account indicato: gli altri account restano"
        + " com'erano")
    void unaSolaRiga() {
        UUID mio = dati.opt("OPT Aurora", "napoli");
        UUID altraOpt = dati.opt("OPT Borea", "napoli");
        UUID banco = dati.banco("Banco Napoli");
        UUID operatore = dati.operatore("Mario Bianchi", "INTERNO_BANCO", "napoli", false);
        preferenze.scegliInterfaccia(banco, TemaInterfaccia.PINGUINI_ALLA_FRAGOLA, AspettoInterfaccia.SCURO);

        Integer righe = transazione.execute(stato ->
            repository.aggiornaInterfaccia(mio, TemaInterfaccia.BANCO_ALIMENTARE, AspettoInterfaccia.AUTOMATICO));

        assertThat(righe).isEqualTo(1);
        assertThat(scelta(mio)).containsExactly("BANCO_ALIMENTARE", "AUTOMATICO");
        assertThat(scelta(altraOpt)).containsExactly("PINGUINI_ALLA_FRAGOLA", "CHIARO");
        assertThat(scelta(banco)).containsExactly("PINGUINI_ALLA_FRAGOLA", "SCURO");
        assertThat(scelta(operatore)).containsExactly("PINGUINI_ALLA_FRAGOLA", "CHIARO");
    }

    @Test
    @DisplayName("Per un account inesistente l'aggiornamento non cambia nulla e il servizio lo segnala")
    void aggiornamentoDiUnAccountInesistente() {
        UUID esistente = dati.banco("Banco Napoli");
        UUID inesistente = UUID.randomUUID();

        Integer righe = transazione.execute(stato ->
            repository.aggiornaInterfaccia(inesistente, TemaInterfaccia.BANCO_ALIMENTARE,
                AspettoInterfaccia.SCURO));

        assertThat(righe).isZero();
        assertThatThrownBy(() -> preferenze.scegliInterfaccia(inesistente, TemaInterfaccia.BANCO_ALIMENTARE,
            AspettoInterfaccia.SCURO)).isInstanceOf(UtenzaNonTrovataException.class);
        assertThat(scelta(esistente)).containsExactly("PINGUINI_ALLA_FRAGOLA", "CHIARO");
    }

    @Test
    @DisplayName("Fra scelte successive resta l'ultima, intera")
    void restaLUltima() {
        UUID opt = dati.opt("OPT Aurora", "napoli");

        preferenze.scegliInterfaccia(opt, TemaInterfaccia.BANCO_ALIMENTARE, AspettoInterfaccia.SCURO);
        preferenze.scegliInterfaccia(opt, TemaInterfaccia.PINGUINI_ALLA_FRAGOLA, AspettoInterfaccia.AUTOMATICO);
        preferenze.scegliInterfaccia(opt, TemaInterfaccia.BANCO_ALIMENTARE, AspettoInterfaccia.CHIARO);

        assertThat(scelta(opt)).containsExactly("BANCO_ALIMENTARE", "CHIARO");
    }

    @ParameterizedTest(name = "tema salvato «{0}»")
    @ValueSource(strings = {"VERDE", "TEMA_RITIRATO", "CHIARO"})
    @DisplayName("Un tema salvato che l'elenco non prevede più si legge come il predefinito, senza errori")
    void temaNonPiuPrevisto(String codice) {
        UUID banco = dati.banco("Banco Napoli");
        jdbc.update("update utenze_account set tema = ?, aspetto = 'SCURO' where id = ?", codice, banco);

        Intestazione intestazione = preferenze.intestazione(banco).orElseThrow();

        assertThat(intestazione.tema()).isEqualTo(TemaInterfaccia.PREDEFINITO);
        assertThat(intestazione.aspetto()).isEqualTo(AspettoInterfaccia.SCURO);
    }

    @ParameterizedTest(name = "aspetto salvato «{0}»")
    @ValueSource(strings = {"DISPOSITIVO", "NOTTE"})
    @DisplayName("Un aspetto salvato che l'elenco non prevede più si legge come il predefinito, senza errori")
    void aspettoNonPiuPrevisto(String codice) {
        UUID banco = dati.banco("Banco Napoli");
        jdbc.update("update utenze_account set tema = 'BANCO_ALIMENTARE', aspetto = ? where id = ?", codice, banco);

        Intestazione intestazione = preferenze.intestazione(banco).orElseThrow();

        assertThat(intestazione.tema()).isEqualTo(TemaInterfaccia.BANCO_ALIMENTARE);
        assertThat(intestazione.aspetto()).isEqualTo(AspettoInterfaccia.PREDEFINITO);
    }

    @Test
    @DisplayName("Dopo una lettura come predefinito, una nuova scelta sostituisce il codice non più previsto")
    void sceltaDopoCodiceRitirato() {
        UUID banco = dati.banco("Banco Napoli");
        jdbc.update("update utenze_account set tema = 'VERDE', aspetto = 'NOTTE' where id = ?", banco);

        preferenze.scegliInterfaccia(banco, TemaInterfaccia.BANCO_ALIMENTARE, AspettoInterfaccia.SCURO);

        assertThat(scelta(banco)).containsExactly("BANCO_ALIMENTARE", "SCURO");
    }

    private UUID account(RuoloUtente ruolo, String nome) {
        return switch (ruolo) {
            case BANCO -> dati.banco(nome);
            case OPT -> dati.opt(nome, "napoli");
            case OPERATORE -> dati.operatore(nome, "INTERNO_BANCO", "napoli", false);
        };
    }

    private List<String> scelta(UUID account) {
        return jdbc.queryForObject("select tema, aspetto from utenze_account where id = ?",
            (riga, n) -> List.of(riga.getString("tema"), riga.getString("aspetto")), account);
    }
}
