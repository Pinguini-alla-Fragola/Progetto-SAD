package it.unina.picus.rendicontazione.compilatori;

import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.rendicontazione.comune.CompilatoriDiProva;
import it.unina.picus.rendicontazione.comune.IntegrazioneServizio;
import it.unina.picus.rendicontazione.comune.UtenzeDiProva;
import it.unina.picus.rendicontazione.compilatori.FotografiaAccount.RuoloCompilatore;
import it.unina.picus.rendicontazione.compilatori.FotografiaAccount.StatoAccount;
import it.unina.picus.rendicontazione.dominio.Compilatori.Nominativo;
import it.unina.picus.rendicontazione.dominio.TipoScheda;
import it.unina.picus.rendicontazione.utenze.ClientUtenze;

/**
 * Replica dei compilatori: gli eventi di Utenze si applicano una volta sola e solo se più recenti di quanto già
 * registrato, anche se arrivano ripetuti o in ordine inverso; la fotografia iniziale si legge a pagine coerenti e non
 * cancella eventi più recenti; gli omonimi seguono la regola di PICUS.
 */
@IntegrazioneServizio
@DisplayName("Replica dei compilatori dagli eventi e dalla fotografia di Utenze")
class ReplicaCompilatoriIntegrazioneTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ConsumatoreEventiUtenze consumatore;
    @Autowired
    private ReplicaCompilatori replica;
    @Autowired
    private ClientUtenze client;
    @Autowired
    private PlatformTransactionManager transazioni;

    private CompilatoriDiProva dati;

    @BeforeEach
    void prepara() {
        dati = new CompilatoriDiProva(jdbc);
        dati.svuota();
    }

    @AfterEach
    void ripristina() {
        dati.svuota();
    }

    @Test
    @DisplayName("Eventi in ordine inverso: resta la fotografia con la sequenza più alta")
    void ordineInverso() {
        UUID account = UUID.randomUUID();
        consumatore.ricevi(evento(UUID.randomUUID(), account, "OPERATORE", "REVOCATO", "Anna Russo", 3));
        consumatore.ricevi(evento(UUID.randomUUID(), account, "OPERATORE", "ATTIVO", "Anna Russo", 2));
        consumatore.ricevi(evento(UUID.randomUUID(), account, "OPERATORE", "IN_ATTESA_DI_ATTIVAZIONE", "Anna", 1));

        assertThat(riga(account)).containsEntry("stato", "REVOCATO").containsEntry("nome", "Anna Russo")
                .containsEntry("sequenza", 3L);
        assertThat(replica.attivi(TipoScheda.OPERATORE)).doesNotContain(account);
    }

    @Test
    @DisplayName("La stessa busta consegnata più volte si applica una volta sola")
    void bustaRipetuta() {
        UUID account = UUID.randomUUID();
        UUID busta = UUID.randomUUID();
        Message messaggio = evento(busta, account, "OPT", "ATTIVO", "OPT Aurora", 7);
        consumatore.ricevi(messaggio);
        jdbc.update("update compilatori set nome = 'cambiato a mano' where account_id = ?", account);
        consumatore.ricevi(messaggio);
        consumatore.ricevi(messaggio);

        assertThat(riga(account)).containsEntry("nome", "cambiato a mano");
        assertThat(jdbc.queryForObject("select count(*) from messaggi_ricevuti where id = ?", Integer.class, busta))
                .isEqualTo(1);
        assertThat(replica.attivi(TipoScheda.OPT)).containsExactly(account);
    }

    @Test
    @DisplayName("Un evento più recente cambia la replica; uno con la stessa sequenza no; un tipo sconosciuto si "
            + "ignora")
    void sequenze() {
        UUID account = UUID.randomUUID();
        assertThat(applica(account, "ATTIVO", "Mario Rossi", 4)).isTrue();
        assertThat(applica(account, "REVOCATO", "Mario Rossi", 4)).isFalse();
        assertThat(applica(account, "REVOCATO", "Mario Rossi", 5)).isTrue();
        assertThat(riga(account)).containsEntry("stato", "REVOCATO");

        UUID busta = UUID.randomUUID();
        consumatore.ricevi(messaggio(busta, """
                {"id":"%s","tipo":"AccountEliminato","versioneSchema":1,"occorsoIl":"2026-12-12T01:00:00Z",
                "dati":{"accountId":"%s"}}""".formatted(busta, account)));
        assertThat(riga(account)).containsEntry("stato", "REVOCATO").containsEntry("sequenza", 5L);
    }

    @Test
    @DisplayName("Omonimi: stesso ruolo, qualsiasi stato, stesso nome senza maiuscole, account diverso")
    void omonimi() {
        UUID mario = UUID.randomUUID();
        UUID altroMario = UUID.randomUUID();
        UUID marioOpt = UUID.randomUUID();
        UUID anna = UUID.randomUUID();
        applica(mario, "ATTIVO", "Mario Rossi", 1);
        applica(altroMario, "REVOCATO", "MARIO ROSSI", 1);
        applica(anna, "ATTIVO", "Anna Russo", 1);
        consumatore.ricevi(evento(UUID.randomUUID(), marioOpt, "OPT", "ATTIVO", "Mario Rossi", 1));

        Map<UUID, Nominativo> nomi = replica.nominativi(Set.of(mario, anna, marioOpt));

        assertThat(nomi.get(mario)).isEqualTo(new Nominativo("Mario Rossi", "INTERNO_BANCO", true));
        assertThat(nomi.get(anna).omonimo()).isFalse();
        assertThat(nomi.get(marioOpt).omonimo()).as("un'OPT non è omonima di un operatore").isFalse();
    }

    @Test
    @DisplayName("La fotografia iniziale si legge a pagine con la sequenza della prima e non sovrascrive eventi più "
            + "recenti")
    void fotografiaIniziale() {
        UUID recente = UUID.randomUUID();
        UUID nuovo = UUID.randomUUID();
        UUID opt = UUID.randomUUID();
        applica(recente, "REVOCATO", "Evento recente", 50);
        jdbc.update("delete from fotografia_compilatori");
        UtenzeDiProva.server().stubFor(get(urlPathEqualTo("/interno/compilatori")).atPriority(1)
                .withQueryParam("pagina", equalTo("0")).withQueryParam("sequenza", absent())
                .willReturn(okJson(pagina(0, """
                        {"accountId":"%s","ruolo":"OPERATORE","stato":"ATTIVO","nome":"Fotografia vecchia",
                        "riferimento":"INTERNO_BANCO","sequenza":20},
                        {"accountId":"%s","ruolo":"OPERATORE","stato":"ATTIVO","nome":"Nuovo","riferimento":null,
                        "sequenza":0}""".formatted(recente, nuovo)))));
        UtenzeDiProva.server().stubFor(get(urlPathEqualTo("/interno/compilatori")).atPriority(1)
                .withQueryParam("pagina", equalTo("1")).withQueryParam("sequenza", equalTo("42"))
                .willReturn(okJson(pagina(1, """
                        {"accountId":"%s","ruolo":"OPT","stato":"IN_ATTESA_DI_ATTIVAZIONE","nome":"OPT Borea",
                        "riferimento":"S-BOREA","sequenza":12}""".formatted(opt)))));

        FotografiaIniziale fotografia = new FotografiaIniziale(client, replica, transazioni);
        assertThat(fotografia.carica()).isTrue();

        assertThat(riga(recente)).containsEntry("nome", "Evento recente").containsEntry("sequenza", 50L);
        assertThat(riga(nuovo)).containsEntry("stato", "ATTIVO").containsEntry("sequenza", 0L);
        assertThat(riga(opt)).containsEntry("riferimento", "S-BOREA");
        assertThat(jdbc.queryForObject("select sequenza from fotografia_compilatori", Long.class)).isEqualTo(42L);
        UtenzeDiProva.server().verify(1, getRequestedFor(urlPathEqualTo("/interno/compilatori"))
                .withQueryParam("sequenza", equalTo("42")));

        assertThat(new FotografiaIniziale(client, replica, transazioni).carica())
                .as("con la fotografia registrata non si rilegge Utenze").isTrue();
        UtenzeDiProva.server().verify(2, getRequestedFor(urlPathEqualTo("/interno/compilatori")));
    }

    private boolean applica(UUID account, String stato, String nome, long sequenza) {
        return Boolean.TRUE.equals(new TransactionTemplate(transazioni).execute(s -> replica.applica(
                new FotografiaAccount(account, RuoloCompilatore.OPERATORE, StatoAccount.valueOf(stato), nome,
                        "INTERNO_BANCO", sequenza))));
    }

    private Map<String, Object> riga(UUID account) {
        return jdbc.queryForMap("select stato, nome, riferimento, sequenza from compilatori where account_id = ?",
                account);
    }

    private static String pagina(int numero, String compilatori) {
        return "{\"sequenza\":42,\"pagina\":%d,\"totalePagine\":2,\"compilatori\":[%s]}".formatted(numero,
                compilatori);
    }

    private static Message evento(UUID busta, UUID account, String ruolo, String stato, String nome, long sequenza) {
        return messaggio(busta, """
                {"id":"%s","tipo":"AccountAggiornato","versioneSchema":1,"occorsoIl":"2026-12-12T01:00:00Z",
                "dati":{"accountId":"%s","ruolo":"%s","stato":"%s","nome":"%s","riferimento":"%s","sequenza":%d}}"""
                .formatted(busta, account, ruolo, stato, nome, "OPT".equals(ruolo) ? "S-1" : "INTERNO_BANCO",
                        sequenza));
    }

    private static Message messaggio(UUID busta, String corpo) {
        MessageProperties proprieta = new MessageProperties();
        proprieta.setMessageId(busta.toString());
        proprieta.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        return new Message(corpo.getBytes(StandardCharsets.UTF_8), proprieta);
    }
}
