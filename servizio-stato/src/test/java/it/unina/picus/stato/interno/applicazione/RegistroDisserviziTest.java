package it.unina.picus.stato.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import it.unina.picus.stato.api.StatoPubblico.Impatto;
import it.unina.picus.stato.api.StatoPubblico.Incidente;
import it.unina.picus.stato.api.StatoPubblico.StatoServizio;
import it.unina.picus.stato.interno.dominio.ComponenteMonitorato;
import it.unina.picus.stato.interno.dominio.ConfermaDisservizi;
import tools.jackson.databind.json.JsonMapper;

/** PERF-103 e STATE-107: episodi dei disservizi rilevati dalle sonde. */
@DisplayName("Disservizi rilevati: oscillazioni, tetto e componenti tolti dalla configurazione")
class RegistroDisserviziTest {
    private static final ComponenteMonitorato PICUS =
            new ComponenteMonitorato("picus", "PICUS", URI.create("http://127.0.0.1:1/salute"), true, false);
    private static final ComponenteMonitorato POSTA =
            new ComponenteMonitorato("posta", "Posta", URI.create("smtp://127.0.0.1:25"), false, true);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @TempDir
    Path cartella;

    private final Orologio orologio = new Orologio(Instant.parse("2026-12-10T08:00:00Z"));

    private RegistroDisservizi registro(ComponenteMonitorato... componenti) {
        var proprieta = new ProprietaStato(List.of(componenti), null, null, cartella.resolve("giorni.json"));
        return new RegistroDisservizi(proprieta, JSON, orologio);
    }

    /** Un campione al minuto, passato dalla conferma come nel ciclo del monitor. */
    private void campione(RegistroDisservizi registro, ConfermaDisservizi conferma, ComponenteMonitorato servizio,
                          StatoServizio stato) {
        orologio.avanza(Duration.ofMinutes(1));
        registro.rileva(servizio, conferma.osserva(stato, orologio.instant()), orologio.instant());
        registro.pubblica(orologio.instant());
    }

    private void episodio(RegistroDisservizi registro, ConfermaDisservizi conferma, ComponenteMonitorato servizio) {
        for (int i = 0; i < 3; i++) campione(registro, conferma, servizio, StatoServizio.NON_DISPONIBILE);
        campione(registro, conferma, servizio, StatoServizio.OPERATIVO);
    }

    @Test
    @DisplayName("100 oscillazioni D, D, D, O a un minuto l'una dall'altra danno un solo episodio con la cronologia")
    void oscillazioniUnSoloEpisodio() {
        var registro = registro(PICUS);
        var conferma = new ConfermaDisservizi();
        for (int i = 0; i < 100; i++) episodio(registro, conferma, PICUS);

        var episodi = registro.elenco().incidenti();
        assertThat(episodi).hasSize(1);
        Incidente unico = episodi.getFirst();
        assertThat(unico.risoltoIl()).isNotNull();
        assertThat(unico.aggiornamenti()).hasSizeLessThanOrEqualTo(RegistroDisservizi.AGGIORNAMENTI);
        assertThat(unico.aggiornamenti()).extracting(a -> a.testo())
                .anyMatch(testo -> testo.startsWith("Il disservizio si è ripresentato."));
        assertThat(unico.aggiornamenti().getFirst().pubblicatoIl()).as("confermato al terzo campione")
                .isEqualTo(unico.iniziatoIl().plus(Duration.ofMinutes(2)));
    }

    @Test
    @DisplayName("Il disservizio confermato al terzo campione inizia dal primo campione di guasto")
    void iniziaDalPrimoCampione() {
        var registro = registro(PICUS);
        var conferma = new ConfermaDisservizi();
        campione(registro, conferma, PICUS, StatoServizio.DEGRADATO);
        var primo = orologio.instant();
        campione(registro, conferma, PICUS, StatoServizio.NON_DISPONIBILE);
        assertThat(registro.elenco().incidenti()).as("non ancora confermato").isEmpty();
        campione(registro, conferma, PICUS, StatoServizio.NON_DISPONIBILE);

        var aperto = registro.elenco().incidenti().getFirst();
        assertThat(aperto.iniziatoIl()).isEqualTo(primo);
        assertThat(aperto.risoltoIl()).isNull();
        assertThat(aperto.impatto()).isEqualTo("CRITICO");
        campione(registro, conferma, PICUS, StatoServizio.OPERATIVO);
        assertThat(registro.elenco().incidenti().getFirst().risoltoIl()).isEqualTo(orologio.instant());
    }

    @Test
    @DisplayName("Il monitor apre il disservizio dal primo guasto e lo somma agli incidenti del team")
    void monitorDalPrimoGuasto() throws InterruptedException {
        var proprieta = new ProprietaStato(List.of(PICUS), null, null, cartella.resolve("giorni.json"));
        var letture = List.of(StatoServizio.OPERATIVO, StatoServizio.NON_DISPONIBILE, StatoServizio.NON_DISPONIBILE,
                StatoServizio.NON_DISPONIBILE, StatoServizio.OPERATIVO).iterator();
        var sonda = new SondaDisponibilita() {
            @Override
            StatoServizio misura(URI indirizzo) {
                return letture.next();
            }
        };
        var archivi = new ConfigurazioneArchivi();
        var percorsi = archivi.percorsiArchivi(proprieta, new ProprietaGestione(null, null, null));
        var registroTeam = new RegistroIncidenti(archivi.archivioIncidenti(percorsi, JSON), proprieta, orologio);
        var calendario = new RegistroManutenzioni(archivi.archivioManutenzioni(percorsi, JSON), proprieta, orologio);
        var monitor = new StatoDaRegistro(proprieta, sonda, new ArchivioGiornaliero(proprieta, JSON), registroTeam,
                calendario, new RegistroDisservizi(proprieta, JSON, orologio), orologio);

        monitor.aggiorna();
        orologio.avanza(Duration.ofMinutes(1));
        var primoGuasto = orologio.instant();
        monitor.aggiorna();
        orologio.avanza(Duration.ofMinutes(1));
        monitor.aggiorna();
        assertThat(monitor.corrente().incidenti()).as("due campioni non bastano").isEmpty();
        orologio.avanza(Duration.ofMinutes(1));
        monitor.aggiorna();
        var confermato = monitor.corrente().incidenti().getFirst();
        assertThat(confermato.iniziatoIl()).isEqualTo(primoGuasto);
        assertThat(confermato.impatto()).isEqualTo("CRITICO");
        orologio.avanza(Duration.ofMinutes(1));
        monitor.aggiorna();
        assertThat(monitor.corrente().incidenti().getFirst().risoltoIl()).isEqualTo(orologio.instant());

        var manuale = registroTeam.apri("Verifica del team", Impatto.MINORE, List.of("picus"));
        assertThat(monitor.corrente().incidenti()).hasSize(2).contains(manuale);
    }

    @Test
    @DisplayName("Un disservizio che torna dopo più di 15 minuti dal ripristino è un episodio nuovo")
    void ricadutaLontanaNuovoEpisodio() {
        var registro = registro(PICUS);
        var conferma = new ConfermaDisservizi();
        episodio(registro, conferma, PICUS);
        orologio.avanza(RegistroDisservizi.RIAPERTURA);
        episodio(registro, conferma, PICUS);

        assertThat(registro.elenco().incidenti()).hasSize(2);
    }

    @Test
    @DisplayName("Oltre 200 episodi conclusi per componente restano i più recenti, nel file e nei dati pubblici")
    void tettoDegliEpisodiConclusi() {
        var registro = registro(PICUS);
        var conferma = new ConfermaDisservizi();
        Instant dopoICinquePiuVecchi = null;
        for (int i = 0; i < RegistroDisservizi.EPISODI_CONCLUSI + 5; i++) {
            episodio(registro, conferma, PICUS);
            if (i == 4) dopoICinquePiuVecchi = orologio.instant();
            orologio.avanza(RegistroDisservizi.RIAPERTURA);
        }
        var limite = dopoICinquePiuVecchi;

        assertThat(registro.elenco().incidenti()).hasSize(RegistroDisservizi.EPISODI_CONCLUSI);
        assertThat(registro(PICUS).elenco().incidenti()).as("riletti dal file")
                .hasSize(RegistroDisservizi.EPISODI_CONCLUSI).allMatch(e -> e.risoltoIl().isAfter(limite));
    }

    @Test
    @DisplayName("Togliere e rimettere un componente tra due avvii non cancella i suoi episodi")
    void componenteToltoERimesso() throws Exception {
        var conPosta = registro(PICUS, POSTA);
        episodio(conPosta, new ConfermaDisservizi(), POSTA);
        assertThat(conPosta.elenco().incidenti()).hasSize(1);

        var senzaPosta = registro(PICUS);
        orologio.avanza(Duration.ofMinutes(1));
        senzaPosta.pubblica(orologio.instant());
        assertThat(senzaPosta.elenco().incidenti()).as("la posta non è più pubblicata").isEmpty();
        assertThat(Files.readString(RegistroDisservizi.archivio(cartella.resolve("giorni.json"))))
                .as("ma il suo episodio resta nel file").contains("posta");

        var rimessa = registro(PICUS, POSTA);
        assertThat(rimessa.elenco().incidenti()).extracting(e -> e.componenti().getFirst()).containsExactly("posta");
    }

    @Test
    @DisplayName("L'episodio aperto di un componente tolto scade quando il suo ultimo aggiornamento esce dalla finestra")
    void apertoDiUnComponenteTolto() {
        var conPosta = registro(PICUS, POSTA);
        var conferma = new ConfermaDisservizi();
        for (int i = 0; i < 3; i++) campione(conPosta, conferma, POSTA, StatoServizio.NON_DISPONIBILE);

        var senzaPosta = registro(PICUS);
        orologio.avanza(Duration.ofDays(89));
        senzaPosta.pubblica(orologio.instant());
        assertThat(registro(PICUS, POSTA).elenco().incidenti()).as("dentro la finestra resta").hasSize(1);

        orologio.avanza(Duration.ofDays(2));
        senzaPosta.pubblica(orologio.instant());
        assertThat(registro(PICUS, POSTA).elenco().incidenti()).as("fuori dalla finestra si elimina").isEmpty();
    }
}
