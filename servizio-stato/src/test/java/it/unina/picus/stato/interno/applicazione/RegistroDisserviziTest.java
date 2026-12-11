package it.unina.picus.stato.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.stato.api.StatoPubblico.Aggiornamento;
import it.unina.picus.stato.api.StatoPubblico.Impatto;
import it.unina.picus.stato.api.StatoPubblico.Incidente;
import it.unina.picus.stato.api.StatoPubblico.Intervallo;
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

    /** Un campione all'ora indicata del 10 dicembre 2026, UTC. */
    private void campioneAlle(RegistroDisservizi registro, ConfermaDisservizi conferma, String ora, StatoServizio stato) {
        campioneAlle(registro, conferma, Instant.parse("2026-12-10T" + ora + ":00Z"), stato);
    }

    private void campioneAlle(RegistroDisservizi registro, ConfermaDisservizi conferma, Instant quando,
                              StatoServizio stato) {
        orologio.avanza(Duration.between(orologio.instant(), quando));
        registro.rileva(PICUS, conferma.osserva(stato, quando), quando);
        registro.pubblica(quando);
    }

    /** Un campione al minuto da {@code da} a {@code a} compresi, con lo stesso stato. */
    private void campioniDalleAlle(RegistroDisservizi registro, ConfermaDisservizi conferma, int da, int a,
                                   StatoServizio stato) {
        for (int minuto = da; minuto <= a; minuto++) campioneAlle(registro, conferma, ora(minuto), stato);
    }

    /** I minuti dalle 9:00. */
    private static String ora(int minutiDalleNove) {
        return "%02d:%02d".formatted(9 + minutiDalleNove / 60, minutiDalleNove % 60);
    }

    private static Instant alle(int minutiDalleNove) {
        return Instant.parse("2026-12-10T" + ora(minutiDalleNove) + ":00Z");
    }

    private void episodio(RegistroDisservizi registro, ConfermaDisservizi conferma, ComponenteMonitorato servizio) {
        for (int i = 0; i < 3; i++) campione(registro, conferma, servizio, StatoServizio.NON_DISPONIBILE);
        campione(registro, conferma, servizio, StatoServizio.OPERATIVO);
    }

    @Test
    @DisplayName("99 oscillazioni D, D, D, O a un minuto l'una dall'altra danno un solo episodio con la cronologia")
    void oscillazioniUnSoloEpisodio() {
        var registro = registro(PICUS);
        var conferma = new ConfermaDisservizi();
        // Tante quante ne stanno in un episodio, con il posto per un aggravamento: oltre ne inizia uno nuovo.
        for (int i = 0; i < RegistroDisservizi.MASSIMO_INTERVALLI - 1; i++) episodio(registro, conferma, PICUS);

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
    @DisplayName("Due guasti critici 9:00-9:04 e 9:14-9:18 sono un solo episodio con due intervalli, 8 minuti in tutto")
    void episodioRiapertoConservaGliIntervalli() {
        var registro = registro(PICUS);
        var conferma = new ConfermaDisservizi();
        campioniDalleAlle(registro, conferma, 0, 3, StatoServizio.NON_DISPONIBILE);
        campioniDalleAlle(registro, conferma, 4, 13, StatoServizio.OPERATIVO);
        campioniDalleAlle(registro, conferma, 14, 15, StatoServizio.NON_DISPONIBILE);
        assertThat(registro.elenco().incidenti().getFirst().risoltoIl()).as("due campioni non riaprono")
                .isEqualTo(alle(4));
        campioniDalleAlle(registro, conferma, 16, 17, StatoServizio.NON_DISPONIBILE);
        campioneAlle(registro, conferma, ora(18), StatoServizio.OPERATIVO);

        var episodi = registro.elenco().incidenti();
        assertThat(episodi).hasSize(1);
        var unico = episodi.getFirst();
        assertThat(unico.iniziatoIl()).isEqualTo(alle(0));
        assertThat(unico.risoltoIl()).isEqualTo(alle(18));
        var attesi = List.of(new Intervallo(alle(0), alle(4), "CRITICO"), new Intervallo(alle(14), alle(18), "CRITICO"));
        assertThat(unico.intervalli()).isEqualTo(attesi);
        assertThat(unico.aggiornamenti()).extracting(Aggiornamento::pubblicatoIl).as("conferme al terzo campione")
                .containsExactly(alle(2), alle(4), alle(16), alle(18));
        assertThat(registro(PICUS).elenco().incidenti()).as("riletto dall'archivio").singleElement()
                .extracting(Incidente::intervalli).isEqualTo(attesi);
    }

    @Test
    @DisplayName("Una ricaduta critica dopo un rallentamento resta nello stesso episodio con la gravità di ogni intervallo")
    void ricadutaDopoUnRallentamento() {
        var registro = registro(PICUS);
        var conferma = new ConfermaDisservizi();
        campioniDalleAlle(registro, conferma, 0, 19, StatoServizio.DEGRADATO);
        campioniDalleAlle(registro, conferma, 20, 29, StatoServizio.OPERATIVO);
        campioniDalleAlle(registro, conferma, 30, 33, StatoServizio.NON_DISPONIBILE);
        campioneAlle(registro, conferma, ora(34), StatoServizio.OPERATIVO);

        assertThat(registro.elenco().incidenti()).singleElement().satisfies(e -> {
            assertThat(e.impatto()).as("l'etichetta tiene l'impatto più grave").isEqualTo("CRITICO");
            assertThat(e.intervalli()).containsExactly(new Intervallo(alle(0), alle(20), "MINORE"),
                    new Intervallo(alle(30), alle(34), "CRITICO"));
        });
    }

    @Test
    @DisplayName("Un rallentamento che diventa indisponibilità chiude il tratto minore e ne apre uno critico")
    void aggravamentoDivideLIntervallo() {
        var registro = registro(PICUS);
        var conferma = new ConfermaDisservizi();
        campioniDalleAlle(registro, conferma, 0, 2, StatoServizio.DEGRADATO);
        campioniDalleAlle(registro, conferma, 3, 5, StatoServizio.NON_DISPONIBILE);
        campioneAlle(registro, conferma, ora(6), StatoServizio.OPERATIVO);

        assertThat(registro.elenco().incidenti()).singleElement().extracting(Incidente::intervalli).isEqualTo(
                List.of(new Intervallo(alle(0), alle(3), "MINORE"), new Intervallo(alle(3), alle(6), "CRITICO")));
    }

    @Test
    @DisplayName("Un guasto critico che torna rallentamento chiude il tratto critico: 4 minuti critici, non 24")
    void attenuazioneChiudeIlTrattoCritico() {
        var registro = registro(PICUS);
        var conferma = new ConfermaDisservizi();
        campioniDalleAlle(registro, conferma, 0, 3, StatoServizio.NON_DISPONIBILE);
        campioniDalleAlle(registro, conferma, 4, 23, StatoServizio.DEGRADATO);
        campioneAlle(registro, conferma, ora(24), StatoServizio.OPERATIVO);

        assertThat(registro.elenco().incidenti()).singleElement().satisfies(e -> {
            assertThat(e.impatto()).as("l'etichetta resta la più grave").isEqualTo("CRITICO");
            assertThat(e.intervalli()).containsExactly(new Intervallo(alle(0), alle(4), "CRITICO"),
                    new Intervallo(alle(4), alle(24), "MINORE"));
        });
    }

    @Test
    @DisplayName("Una ricaduta minore che si aggrava senza ripristino apre un tratto critico anche se l'episodio era già critico")
    void aggravamentoDiUnaRicadutaMinore() {
        var registro = registro(PICUS);
        var conferma = new ConfermaDisservizi();
        campioniDalleAlle(registro, conferma, 0, 3, StatoServizio.NON_DISPONIBILE);
        campioniDalleAlle(registro, conferma, 4, 5, StatoServizio.OPERATIVO);
        campioniDalleAlle(registro, conferma, 6, 8, StatoServizio.DEGRADATO);
        campioniDalleAlle(registro, conferma, 9, 25, StatoServizio.NON_DISPONIBILE);

        assertThat(registro.elenco().incidenti()).singleElement().satisfies(e -> {
            assertThat(e.risoltoIl()).isNull();
            assertThat(e.intervalli()).containsExactly(new Intervallo(alle(0), alle(4), "CRITICO"),
                    new Intervallo(alle(6), alle(9), "MINORE"), new Intervallo(alle(9), null, "CRITICO"));
        });
    }

    @Test
    @DisplayName("Cambi di gravità oltre il tetto proseguono in un episodio nuovo senza perdere né aggiungere minuti")
    void tettoDeiCambiDiGravita() {
        var registro = registro(PICUS);
        var conferma = new ConfermaDisservizi();
        int campioni = 2 + RegistroDisservizi.MASSIMO_INTERVALLI + 30;
        for (int minuto = 0; minuto < campioni; minuto++) {
            var stato = minuto < 2 || minuto % 2 == 0 ? StatoServizio.NON_DISPONIBILE : StatoServizio.DEGRADATO;
            campioneAlle(registro, conferma, alle(minuto), stato);
        }
        campioneAlle(registro, conferma, alle(campioni), StatoServizio.OPERATIVO);

        var episodi = registro.elenco().incidenti();
        assertThat(episodi).hasSize(2).allSatisfy(e ->
                assertThat(e.intervalli()).hasSizeLessThanOrEqualTo(RegistroDisservizi.MASSIMO_INTERVALLI));
        var tratti = episodi.stream().flatMap(e -> e.intervalli().stream()).toList();
        for (int i = 1; i < tratti.size(); i++) {
            assertThat(tratti.get(i).da()).as("tratti contigui").isEqualTo(tratti.get(i - 1).a());
            assertThat(tratti.get(i).impatto()).as("gravità alternate").isNotEqualTo(tratti.get(i - 1).impatto());
        }
        assertThat(tratti.getFirst().da()).isEqualTo(alle(0));
        assertThat(tratti.getLast().a()).isEqualTo(alle(campioni));
    }

    @Test
    @DisplayName("Oltre il tetto di intervalli una ricaduta apre un episodio nuovo e gli intervalli restano esatti")
    void tettoDegliIntervalli() {
        var registro = registro(PICUS);
        var conferma = new ConfermaDisservizi();
        var inizio = Instant.parse("2026-12-10T22:30:00Z");
        int guasti = RegistroDisservizi.MASSIMO_INTERVALLI + 1;
        // Guasti di 4 minuti separati da 14 minuti operativi: il terzo cade già nel giorno italiano successivo.
        for (int guasto = 0; guasto < guasti; guasto++) {
            for (int minuto = 0; minuto < 18; minuto++) {
                var stato = minuto < 4 ? StatoServizio.NON_DISPONIBILE : StatoServizio.OPERATIVO;
                campioneAlle(registro, conferma, inizio.plus(Duration.ofMinutes(guasto * 18L + minuto)), stato);
            }
        }

        var episodi = registro.elenco().incidenti();
        assertThat(episodi).hasSize(2).allSatisfy(e ->
                assertThat(e.intervalli()).hasSizeLessThanOrEqualTo(RegistroDisservizi.MASSIMO_INTERVALLI));
        assertThat(episodi.getFirst().intervalli()).as("il primo giorno resta di 8 minuti").startsWith(
                new Intervallo(inizio, inizio.plus(Duration.ofMinutes(4)), "CRITICO"),
                new Intervallo(inizio.plus(Duration.ofMinutes(18)), inizio.plus(Duration.ofMinutes(22)), "CRITICO"));
        assertThat(episodi.stream().flatMap(e -> e.intervalli().stream())
                .mapToLong(i -> Duration.between(i.da(), i.a()).toMinutes()).sum())
                .as("nessun minuto operativo nel conteggio").isEqualTo(4L * guasti);
        assertThat(registro(PICUS).elenco().incidenti()).as("riletti dall'archivio").isEqualTo(episodi);
    }

    @ParameterizedTest(name = "ricaduta {0} minuti dopo il ripristino")
    @ValueSource(ints = {14, 15, 16})
    @DisplayName("La soglia di riapertura si misura dal primo campione della ricaduta, non dalla conferma")
    void sogliaDalPrimoCampione(int minuti) {
        var registro = registro(PICUS);
        var conferma = new ConfermaDisservizi();
        campioniDalleAlle(registro, conferma, 0, 3, StatoServizio.NON_DISPONIBILE);
        campioneAlle(registro, conferma, ora(4), StatoServizio.OPERATIVO);
        var id = registro.elenco().incidenti().getFirst().id();

        campioniDalleAlle(registro, conferma, 4 + minuti, 5 + minuti, StatoServizio.NON_DISPONIBILE);
        assertThat(registro.elenco().incidenti()).as("prima del terzo campione nulla cambia").singleElement()
                .extracting(Incidente::risoltoIl).isEqualTo(alle(4));
        campioneAlle(registro, conferma, ora(6 + minuti), StatoServizio.NON_DISPONIBILE);

        var episodi = registro.elenco().incidenti();
        if (minuti <= 15) {
            assertThat(episodi).singleElement().satisfies(e -> {
                assertThat(e.id()).isEqualTo(id);
                assertThat(e.risoltoIl()).isNull();
                assertThat(e.intervalli()).last().isEqualTo(new Intervallo(alle(4 + minuti), null, "CRITICO"));
            });
        } else {
            assertThat(episodi).hasSize(2);
            assertThat(episodi.getLast().id()).isNotEqualTo(id);
            assertThat(episodi.getLast().iniziatoIl()).isEqualTo(alle(4 + minuti));
        }
    }

    @Test
    @DisplayName("Un episodio salvato senza intervalli dura dall'inizio alla risoluzione e si riapre con un intervallo nuovo")
    void archivioSenzaIntervalli() throws Exception {
        var vecchio = new Incidente("vecchio", "Disservizio di PICUS", "CRITICO", List.of("picus"), alle(0), alle(4),
                List.of(new Aggiornamento(alle(2), "La sonda ha rilevato l’indisponibilità.")));
        var testo = JSON.writeValueAsString(List.of(vecchio));
        Files.writeString(RegistroDisservizi.archivio(cartella.resolve("giorni.json")),
                JSON.writeValueAsString(JSON.readValue(testo, List.class).stream()
                        .map(e -> { ((Map<?, ?>) e).remove("intervalli"); return e; }).toList()));

        var registro = registro(PICUS);
        assertThat(registro.elenco().incidenti()).singleElement().extracting(Incidente::intervalli).isNull();
        campioniDalleAlle(registro, new ConfermaDisservizi(), 10, 12, StatoServizio.NON_DISPONIBILE);

        assertThat(registro.elenco().incidenti()).singleElement().satisfies(e -> {
            assertThat(e.id()).isEqualTo("vecchio");
            assertThat(e.intervalli()).containsExactly(new Intervallo(alle(0), alle(4), "CRITICO"), new Intervallo(alle(10), null, "CRITICO"));
        });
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
