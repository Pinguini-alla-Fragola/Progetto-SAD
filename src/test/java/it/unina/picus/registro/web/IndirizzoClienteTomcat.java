package it.unina.picus.registro.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

import it.unina.picus.registro.RegistroDiProva;

/**
 * Base dei test di integrazione della #376 sull'indirizzo IP annotato nel registro (story #373, criterio 4), su
 * Tomcat reale avviato su una porta libera e PostgreSQL 17.
 *
 * L'interpretazione di X-Forwarded-For è di Tomcat (RemoteIpValve), non dell'applicazione: MockMvc non la esegue,
 * quindi questi casi richiedono un server vero. Ogni sottoclasse avvia Tomcat con una diversa configurazione del
 * proxy e manda le richieste da 127.0.0.1 con il client HTTP del JDK.
 *
 * La richiesta usata è un login JSON senza sessione né token CSRF: viene respinta, ma è un accesso e come tale si
 * annota sempre, senza account. Il registro si legge direttamente dalla tabella, svuotata prima di ogni caso.
 *
 * Ogni configurazione del proxy richiede un proprio Tomcat, quindi un proprio contesto Spring e un proprio
 * PostgreSQL: le sottoclassi sono solo quelle che cambiano davvero la configurazione. Quella senza proxy usa la
 * configurazione predefinita con {@code @IntegrazioneTomcat}, come le altre classi su Tomcat reale, e ne condivide il
 * contesto.
 */
@Tag("integrazione")
@Tag("task-376")
abstract class IndirizzoClienteTomcat {

    /** Indirizzo da cui il client del test si collega. */
    static final String CONNESSIONE = "127.0.0.1";
    /** Indirizzo pubblico del client dichiarato in X-Forwarded-For. */
    static final String CLIENT = "203.0.113.7";

    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    private int porta;
    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void svuota() {
        RegistroDiProva.svuota(jdbc);
    }

    /**
     * Prova un accesso con le intestazioni indicate e restituisce l'unica voce annotata.
     *
     * @param intestazioni nome e valore delle intestazioni da aggiungere, a coppie
     * @return colonne della voce: esito, account_id e indirizzo_ip
     * @throws Exception se la richiesta non arriva al server
     */
    Map<String, Object> accesso(String... intestazioni) throws Exception {
        HttpRequest.Builder richiesta = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + porta
                + ClientRegistro.LOGIN))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(ClientRegistro.loginSenzaAccount()));
        for (int i = 0; i < intestazioni.length; i += 2) {
            richiesta.header(intestazioni[i], intestazioni[i + 1]);
        }
        HttpResponse<String> risposta = http.send(richiesta.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(risposta.statusCode()).as("l'accesso senza credenziali valide è respinto").isBetween(400, 499);

        List<Map<String, Object>> voci = jdbc.queryForList(
            "select esito, account_id, indirizzo_ip from registro_operazioni where operazione = 'ACCESSO'");
        assertThat(voci).as("una sola voce per l'accesso").hasSize(1);
        Map<String, Object> voce = voci.getFirst();
        assertThat(voce.get("esito")).isEqualTo("NEGATA");
        assertThat(voce.get("account_id")).isNull();
        return voce;
    }

    /**
     * Indirizzo annotato per un accesso con le intestazioni indicate.
     *
     * @param intestazioni nome e valore delle intestazioni, a coppie
     * @return indirizzo IP della voce
     * @throws Exception se la richiesta non arriva al server
     */
    String indirizzoAnnotato(String... intestazioni) throws Exception {
        return (String) accesso(intestazioni).get("indirizzo_ip");
    }
}
