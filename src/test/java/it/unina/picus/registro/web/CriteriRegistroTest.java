package it.unina.picus.registro.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;

import it.unina.picus.registro.interno.dominio.EsitoOperazione;
import it.unina.picus.registro.interno.dominio.FiltroRegistro;
import it.unina.picus.registro.web.CriteriRegistro.Richiesta;
import it.unina.picus.shared.ParametriElenco;
import it.unina.picus.shared.ParametriElencoNonValidiException;
import it.unina.picus.shared.operazioni.GruppoOperazioni;
import it.unina.picus.shared.operazioni.OperazioneTracciata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Test di unità della #376 sulla lettura dei filtri del registro dai parametri della richiesta (story #373,
 * criterio 5).
 *
 * Classi di equivalenza per ogni filtro (assente, valido, non valido), tabella decisionale gruppo x operazione e
 * valori limite sul periodo: giorni interi di Roma con primo e ultimo compresi, anche a cavallo del cambio dell'ora.
 */
@Tag("task-376")
@Tag("unit")
@DisplayName("#376 Filtri del registro dai parametri della richiesta")
class CriteriRegistroTest {

    private static final PercorsiTracciati PERCORSI = new PercorsiTracciati(List.of(
        OperazioneTracciata.comando(GruppoOperazioni.ACCESSI, "ACCESSO", "Accesso", HttpMethod.POST,
            "/api/auth/login").accesso(),
        OperazioneTracciata.comando(GruppoOperazioni.ACCESSI, "USCITA", "Uscita", HttpMethod.POST,
            "/api/auth/logout"),
        OperazioneTracciata.comando(GruppoOperazioni.UTENZE, "OPT_REVOCA", "Revoca di un'OPT", HttpMethod.POST,
            "/api/opt/{id}/revoca")));

    private static Richiesta vuota() {
        return new Richiesta(null, null, null, null, null, null, null);
    }

    private static FiltroRegistro leggi(Richiesta richiesta) {
        ParametriElenco parametri = new ParametriElenco();
        FiltroRegistro filtro = CriteriRegistro.leggi(parametri, PERCORSI, richiesta);
        parametri.verifica();
        return filtro;
    }

    private static Map<String, String> errori(Richiesta richiesta) {
        ParametriElenco parametri = new ParametriElenco();
        CriteriRegistro.leggi(parametri, PERCORSI, richiesta);
        try {
            parametri.verifica();
        } catch (ParametriElencoNonValidiException e) {
            return e.campi();
        }
        return Map.of();
    }

    @Test
    @DisplayName("Senza parametri nessun filtro")
    void senzaParametri() {
        assertThat(leggi(vuota())).isEqualTo(FiltroRegistro.TUTTO);
        assertThat(leggi(new Richiesta("", " ", "", "", "", "", ""))).isEqualTo(FiltroRegistro.TUTTO);
    }

    @Test
    @DisplayName("Il periodo va dalla mezzanotte di Roma del primo giorno alla mezzanotte dopo l'ultimo")
    void periodoInOraDiRoma() {
        FiltroRegistro inverno = leggi(new Richiesta("2026-12-01", "2026-12-10", null, null, null, null, null));
        FiltroRegistro estate = leggi(new Richiesta("2026-07-01", "2026-07-01", null, null, null, null, null));

        assertThat(inverno.dal()).isEqualTo(Instant.parse("2026-11-30T23:00:00Z"));
        assertThat(inverno.al()).isEqualTo(Instant.parse("2026-12-10T23:00:00Z"));
        assertThat(estate.dal()).isEqualTo(Instant.parse("2026-06-30T22:00:00Z"));
        assertThat(estate.al()).isEqualTo(Instant.parse("2026-07-01T22:00:00Z"));
    }

    @Test
    @DisplayName("A cavallo dell'ora legale il giorno resta quello di Roma (29 marzo 2026, giorno di 23 ore)")
    void cambioDellOra() {
        FiltroRegistro filtro = leggi(new Richiesta("2026-03-29", "2026-03-29", null, null, null, null, null));

        assertThat(filtro.dal()).isEqualTo(Instant.parse("2026-03-28T23:00:00Z"));
        assertThat(filtro.al()).isEqualTo(Instant.parse("2026-03-29T22:00:00Z"));
    }

    @Test
    @DisplayName("Il periodo può essere aperto da un lato")
    void periodoAperto() {
        FiltroRegistro soloDal = leggi(new Richiesta("2026-12-01", null, null, null, null, null, null));
        FiltroRegistro soloAl = leggi(new Richiesta(null, "2026-12-01", null, null, null, null, null));

        assertThat(soloDal.dal()).isNotNull();
        assertThat(soloDal.al()).isNull();
        assertThat(soloAl.dal()).isNull();
        assertThat(soloAl.al()).isEqualTo(Instant.parse("2026-12-01T23:00:00Z"));
    }

    @Test
    @DisplayName("Una data finale prima di quella iniziale è un errore sul campo «al»")
    void periodoRovesciato() {
        assertThat(errori(new Richiesta("2026-12-10", "2026-12-09", null, null, null, null, null)))
            .containsEntry("al", "La data finale precede quella iniziale");
        assertThat(errori(new Richiesta("2026-12-10", "2026-12-10", null, null, null, null, null))).isEmpty();
    }

    @ParameterizedTest(name = "data non valida: {0}")
    @CsvSource({"14/03/2026", "2026-02-30", "2026-13-01", "ieri", "2026-3-1"})
    @DisplayName("Una data non valida è un errore sul suo campo")
    void dataNonValida(String data) {
        assertThat(errori(new Richiesta(data, null, null, null, null, null, null))).containsKey("dal");
        assertThat(errori(new Richiesta(null, data, null, null, null, null, null))).containsKey("al");
    }

    @Test
    @DisplayName("Il gruppo diventa l'insieme dei suoi codici, senza distinguere maiuscole e minuscole")
    void gruppo() {
        assertThat(leggi(new Richiesta(null, null, "ACCESSI", null, null, null, null)).operazioni())
            .containsExactlyInAnyOrder("ACCESSO", "USCITA");
        assertThat(leggi(new Richiesta(null, null, " accessi ", null, null, null, null)).operazioni())
            .containsExactlyInAnyOrder("ACCESSO", "USCITA");
    }

    @Test
    @DisplayName("Un gruppo senza operazioni dichiarate non trova nulla")
    void gruppoVuoto() {
        FiltroRegistro filtro = leggi(new Richiesta(null, null, "MONITORAGGIO", null, null, null, null));

        assertThat(filtro.operazioni()).isEmpty();
        assertThat(filtro.impossibile()).isTrue();
    }

    @Test
    @DisplayName("Un'operazione da sola filtra solo quella")
    void operazione() {
        assertThat(leggi(new Richiesta(null, null, null, "OPT_REVOCA", null, null, null)).operazioni())
            .containsExactly("OPT_REVOCA");
    }

    @Test
    @DisplayName("Gruppo e operazione insieme: dello stesso gruppo vale l'operazione, di un altro gruppo nulla")
    void gruppoEOperazione() {
        FiltroRegistro coerente = leggi(new Richiesta(null, null, "ACCESSI", "USCITA", null, null, null));
        FiltroRegistro incoerente = leggi(new Richiesta(null, null, "UTENZE", "USCITA", null, null, null));

        assertThat(coerente.operazioni()).containsExactly("USCITA");
        assertThat(incoerente.operazioni()).isEmpty();
        assertThat(incoerente.impossibile()).isTrue();
    }

    @Test
    @DisplayName("Un gruppo o un'operazione che non esistono sono un errore sul campo")
    void gruppoOOperazioneSconosciuti() {
        assertThat(errori(new Richiesta(null, null, "AMMINISTRAZIONE", null, null, null, null)))
            .containsEntry("gruppo", "Filtro non valido");
        assertThat(errori(new Richiesta(null, null, null, "CANCELLA_TUTTO", null, null, null)))
            .containsEntry("operazione", "Filtro non valido");
    }

    @ParameterizedTest(name = "esito {0}")
    @CsvSource({"RIUSCITA", "NEGATA", "NON_VALIDA", "CONFLITTO", "ERRORE"})
    @DisplayName("Ogni esito filtra solo sé stesso")
    void esito(EsitoOperazione esito) {
        String minuscolo = esito.name().toLowerCase(Locale.ROOT);

        assertThat(leggi(new Richiesta(null, null, null, null, minuscolo, null, null)).esiti())
            .containsExactly(esito);
    }

    @Test
    @DisplayName("«Non riuscite» raccoglie tutti gli esiti tranne Riuscita")
    void nonRiuscite() {
        Set<EsitoOperazione> esiti = leggi(new Richiesta(null, null, null, null, CriteriRegistro.NON_RIUSCITE, null,
            null)).esiti();

        assertThat(esiti).isEqualTo(EnumSet.complementOf(EnumSet.of(EsitoOperazione.RIUSCITA)));
    }

    @Test
    @DisplayName("Ruolo e account si leggono; valori sconosciuti sono errori sul loro campo")
    void ruoloEAccount() {
        UUID account = UUID.randomUUID();

        FiltroRegistro filtro = leggi(new Richiesta(null, null, null, null, null, "opt", account.toString()));

        assertThat(filtro.ruolo()).isEqualTo(RuoloUtente.OPT);
        assertThat(filtro.accountId()).isEqualTo(account);
        assertThat(errori(new Richiesta(null, null, null, null, "SCONOSCIUTO", "ADMIN", "mario.rossi@picus.test")))
            .containsEntry("esito", "Filtro non valido")
            .containsEntry("ruolo", "Filtro non valido")
            .containsEntry("account", "Identificativo non valido");
    }

    @Test
    @DisplayName("Più parametri non validi si segnalano tutti insieme")
    void piuErrori() {
        assertThatThrownBy(() -> leggi(new Richiesta("x", "y", "z", "w", "v", "u", "t")))
            .isInstanceOf(ParametriElencoNonValidiException.class)
            .satisfies(e -> assertThat(((ParametriElencoNonValidiException) e).campi())
                .containsKeys("dal", "al", "gruppo", "operazione", "esito", "ruolo", "account"));
    }
}
