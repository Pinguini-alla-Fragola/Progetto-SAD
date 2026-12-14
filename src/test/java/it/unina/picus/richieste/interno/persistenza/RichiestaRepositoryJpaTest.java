package it.unina.picus.richieste.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.InvioRichiesteApi;
import it.unina.picus.richieste.api.RichiesteApi.DatiInvio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;
import it.unina.picus.richieste.interno.dominio.CaricoErogatore;
import it.unina.picus.richieste.interno.dominio.FiltroRichieste;
import it.unina.picus.richieste.interno.dominio.FiltroRichieste.Corrispondenze;
import it.unina.picus.richieste.interno.dominio.OrigineTransizione;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Persistenza degli invii su PostgreSQL (#48, criteri 1 e 2 della #99): il vincolo univoco su
 * titolare e riferimento con {@code ON CONFLICT} riconosce i ritenti anche concorrenti, e gli
 * elenchi seguono l'ordine cronologico con l'UUID come criterio di parità.
 */
@IntegrazionePostgresql
@DisplayName("Repository delle richieste su PostgreSQL")
class RichiestaRepositoryJpaTest {

    private static final UUID PARI_MINORE = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID PARI_MAGGIORE = UUID.fromString("00000000-0000-0000-0000-000000000002");
    /** Una pagina che contiene tutte le richieste di questi casi. */
    private static final Paginazione TUTTO = new Paginazione(0, Paginazione.DIMENSIONE_MASSIMA);
    private static final OrigineTransizione ORIGINE =
            OrigineTransizione.automatica(Instant.parse("2026-11-10T10:00:00Z"));

    @Autowired
    private InvioRichiesteApi invio;

    @Autowired
    private RichiestaRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transazioni;

    private DatiSintetici dati;
    private long m01;
    private IdentitaAutenticata titolare;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        m01 = dati.misura("M01");
        titolare = new IdentitaAutenticata(dati.opt("OPT titolare", "napoli"), RuoloUtente.OPT);
    }

    @Test
    @DisplayName("Q-10: l'ultimo confermato conta fino all'inizio incluso e rimane nello storico")
    void confineCarico() {
        var inizio = Instant.parse("2027-01-02T09:00:00Z");
        UUID id = dati.operatore("Operatore", "INTERNO_BANCO", "napoli", false, m01);
        UUID pratica = dati.appuntamento(titolare.accountId(), m01, id, inizio, "CONFERMATA");
        var atteso = new CaricoErogatore(1, 0, inizio);
        assertThat(repository.carichi(inizio.minus(Duration.ofHours(12)))).containsEntry(id, atteso);
        assertThat(repository.carichi(inizio.minusNanos(1))).containsEntry(id, atteso);
        assertThat(repository.carichi(inizio)).containsEntry(id, atteso);
        assertThat(repository.carichi(inizio.plusNanos(1))).doesNotContainKey(id);
        assertThat(dati.stato(pratica)).isEqualTo("CONFERMATA");
    }

    @Test
    @DisplayName("Due proposte anche scadute contano una volta, con azzeramenti indipendenti per erogatore")
    void carichiIndipendenti() {
        long m02 = dati.misura("M02");
        UUID id = dati.operatore("Esterno", "ESTERNO_PAGATO_BANCO", "napoli", false, m01, m02);
        UUID altro = dati.operatore("Interno", "INTERNO_BANCO", "napoli", false, m01);
        Instant adesso = Instant.parse("2027-01-02T09:00:00Z");
        Instant domani = adesso.plus(Duration.ofDays(1));
        UUID daFissare = dati.richiesta(titolare.accountId(), m02, "portici", "IN_PROGRAMMAZIONE",
                adesso.minus(Duration.ofDays(3)));
        jdbc.update("update richieste set erogatore_id = ?, erogatore_ambito = 'COMUNE_LIMITROFO' where id = ?",
                id, daFissare);
        for (int numero = 1; numero <= 2; numero++) {
            jdbc.update("""
                    insert into richieste_proposte (id, richiesta_id, numero, autore, autore_id, modalita,
                        data_ora, proposta_il, superata_il) values (?, ?, ?, 'EROGATORE', ?, 'A_DISTANZA', ?, ?, ?)
                    """, UUID.randomUUID(), daFissare, numero, id, Timestamp.from(adesso.minusSeconds(60)),
                    Timestamp.from(adesso.minusSeconds(3600)), numero == 1 ? Timestamp.from(adesso.minusSeconds(90)) : null);
        }
        UUID prima = dati.appuntamento(titolare.accountId(), m01, id, adesso, "CONFERMATA");
        dati.appuntamento(titolare.accountId(), m02, id, domani, "CONFERMATA");
        dati.appuntamento(titolare.accountId(), m01, altro, domani.plusSeconds(60), "CONFERMATA");
        assertThat(repository.carichi(adesso)).containsEntry(id, new CaricoErogatore(2, 1, adesso));
        for (int i = 0; i < 2; i++) {
            jdbc.update("update richieste set stato = 'ANNULLATA' where id = ?", prima);
            assertThat(repository.carichi(adesso)).containsEntry(id, new CaricoErogatore(1, 1, domani));
        }
        var dopo = domani.plusSeconds(1);
        assertThat(repository.carichi(dopo)).containsEntry(id, new CaricoErogatore(0, 1, null))
                .containsEntry(altro, new CaricoErogatore(1, 0, domani.plusSeconds(60)));
        for (String esito : List.of("RIFIUTATA", "ANNULLATA")) {
            jdbc.update("update richieste set stato = ? where id = ?", esito, daFissare);
            assertThat(repository.carichi(dopo)).doesNotContainKey(id);
            assertThat(dati.erogatoreAssegnato(daFissare)).isEqualTo(id);
        }
    }

    @RepeatedTest(3)
    @DisplayName("Ritenti simultanei con lo stesso riferimento e dati creano una sola richiesta e restituiscono lo stesso id")
    void ritentiConcorrenti() throws Exception {
        UUID riferimento = UUID.randomUUID();
        var datiInvio = new DatiInvio(m01, TipoDestinatario.PERSONA, "napoli", "Bisogno generico");
        List<Callable<Object>> comandi = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            comandi.add(() -> invio.invia(titolare, datiInvio, riferimento));
        }

        var esiti = inParallelo(comandi);

        assertThat(jdbc.queryForObject("select count(*) from richieste", Integer.class)).isEqualTo(1);
        Map<String, Object> salvata = rigaPerInvio(riferimento);
        assertThat(esiti).allSatisfy(esito -> assertThat(esito)
                .isInstanceOfSatisfying(RichiestaSintesi.class, sintesi -> {
                    assertThat(sintesi.id()).isEqualTo(salvata.get("id"));
                    // Il comando vincente risponde con l'istante in memoria, PostgreSQL lo salva al microsecondo.
                    assertThat(Duration.between(((Timestamp) salvata.get("inviata_il")).toInstant(),
                            sintesi.inviataIl()).abs()).isLessThan(Duration.ofNanos(1_000));
                }));
        assertThat(salvata.get("tipo_destinatario")).isEqualTo("PERSONA");
        assertThat(salvata.get("description")).isEqualTo("Bisogno generico");
    }

    @RepeatedTest(3)
    @DisplayName("Ritenti simultanei con lo stesso riferimento e dati diversi: una richiesta, gli altri in conflitto")
    void riferimentoConcorrenteConDatiDiversi() throws Exception {
        UUID riferimento = UUID.randomUUID();
        var persona = new DatiInvio(m01, TipoDestinatario.PERSONA, "napoli", null);
        var nucleo = new DatiInvio(m01, TipoDestinatario.NUCLEO, "napoli", null);

        var esiti = inParallelo(List.of(
                () -> invio.invia(titolare, persona, riferimento),
                () -> invio.invia(titolare, nucleo, riferimento)));

        // inParallelo conserva l'ordine: l'indice dell'esito riuscito indica i dati che devono essere salvati.
        boolean vinceIlPrimo = esiti.get(0) instanceof RichiestaSintesi;
        Object riuscito = esiti.get(vinceIlPrimo ? 0 : 1);
        assertThat(riuscito).isInstanceOf(RichiestaSintesi.class);
        assertThat(esiti.get(vinceIlPrimo ? 1 : 0)).isInstanceOf(ConflittoRichiestaException.class);
        assertThat(jdbc.queryForObject("select count(*) from richieste", Integer.class)).isEqualTo(1);

        Map<String, Object> salvata = rigaPerInvio(riferimento);
        assertThat(((RichiestaSintesi) riuscito).id()).isEqualTo(salvata.get("id"));
        assertThat(salvata.get("tipo_destinatario")).isEqualTo(vinceIlPrimo ? "PERSONA" : "NUCLEO");
        assertThat(salvata.get("titolare_id")).isEqualTo(titolare.accountId());
    }

    @Test
    @DisplayName("Invii senza riferimento con dati uguali restano richieste distinte")
    void inviiSenzaRiferimento() {
        var datiInvio = new DatiInvio(m01, TipoDestinatario.PERSONA, "napoli", null);

        var primo = invio.invia(titolare, datiInvio, null);
        var secondo = invio.invia(titolare, datiInvio, null);

        assertThat(primo.id()).isNotEqualTo(secondo.id());
        assertThat(jdbc.queryForObject("select count(*) from richieste", Integer.class)).isEqualTo(2);
    }

    @Test
    @DisplayName("Coda ed elenco del titolare in ordine di invio e, a parità, di UUID; la coda esclude gli esiti")
    void ordinamentoPersistito() {
        Instant base = Instant.parse("2026-11-10T09:00:00Z");
        UUID altraOpt = dati.opt("OPT altra", "portici");
        // Due pratiche della stessa titolare con lo stesso istante e UUID fissi inseriti in ordine
        // inverso: senza lo spareggio per UUID l'ordine fisico non coinciderebbe con quello atteso.
        richiestaConId(PARI_MAGGIORE, titolare.accountId(), "PRESA_IN_CARICO", base);
        richiestaConId(PARI_MINORE, titolare.accountId(), "CREATA", base);
        UUID tardiva = dati.richiesta(titolare.accountId(), m01, "napoli", "CREATA", base.plusSeconds(60));
        UUID annullata = dati.richiesta(titolare.accountId(), m01, "napoli", "ANNULLATA", base.minusSeconds(60));
        UUID altrui = dati.richiesta(altraOpt, m01, "portici", "IN_PROGRAMMAZIONE", base.plusSeconds(30));

        assertThat(repository.codaBanco(FiltroRichieste.TUTTE, TUTTO)).extracting(r -> r.id())
                .containsExactly(PARI_MINORE, PARI_MAGGIORE, altrui, tardiva);
        assertThat(repository.cercaPerTitolare(titolare.accountId(), FiltroRichieste.TUTTE, TUTTO))
                .extracting(r -> r.id())
                .containsExactly(annullata, PARI_MINORE, PARI_MAGGIORE, tardiva);
        assertThat(repository.cercaPerTitolare(altraOpt, FiltroRichieste.TUTTE, TUTTO)).extracting(r -> r.id())
                .containsExactly(altrui);
    }

    @Test
    @DisplayName("Le pagine seguono lo stesso ordine dell'elenco intero e il totale conta tutte le righe")
    void pagineDellaCoda() {
        Instant base = Instant.parse("2026-11-10T09:00:00Z");
        List<UUID> attese = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            attese.add(dati.richiesta(titolare.accountId(), m01, "napoli", "CREATA", base.plusSeconds(i)));
        }

        assertThat(repository.codaBanco(FiltroRichieste.TUTTE, new Paginazione(0, 2))).extracting(r -> r.id())
                .containsExactlyElementsOf(attese.subList(0, 2));
        assertThat(repository.codaBanco(FiltroRichieste.TUTTE, new Paginazione(2, 2))).extracting(r -> r.id())
                .containsExactly(attese.get(4));
        assertThat(repository.codaBanco(FiltroRichieste.TUTTE, new Paginazione(3, 2))).isEmpty();
        assertThat(repository.contaCodaBanco(FiltroRichieste.TUTTE)).isEqualTo(5);
        var recenti = new FiltroRichieste(null, List.of(), true);
        assertThat(repository.codaBanco(recenti, new Paginazione(0, 2))).extracting(r -> r.id())
                .containsExactly(attese.get(4), attese.get(3));
        assertThat(repository.cercaPerTitolare(titolare.accountId(), recenti, new Paginazione(1, 3)))
                .extracting(r -> r.id()).containsExactly(attese.get(1), attese.get(0));
        assertThat(repository.contaPerTitolare(titolare.accountId(), recenti)).isEqualTo(5);
    }

    @Test
    @DisplayName("Stato e corrispondenze del testo filtrano tutta la coda; una richiesta basta che citi un nome trovato")
    void filtriDellaCoda() {
        Instant base = Instant.parse("2026-11-10T09:00:00Z");
        long m02 = dati.misura("M02");
        UUID altraOpt = dati.opt("OPT altra", "portici");
        UUID creataM01 = dati.richiesta(titolare.accountId(), m01, "napoli", "CREATA", base);
        UUID presaM02 = dati.richiesta(titolare.accountId(), m02, "napoli", "PRESA_IN_CARICO", base.plusSeconds(1));
        UUID altruiPortici = dati.richiesta(altraOpt, m02, "portici", "CREATA", base.plusSeconds(2));
        dati.richiesta(altraOpt, m01, "portici", "ANNULLATA", base.plusSeconds(3));

        var creata = new FiltroRichieste(StatoRichiesta.CREATA, List.of(), false);
        assertThat(repository.codaBanco(creata, TUTTO)).extracting(r -> r.id()).containsExactly(creataM01, altruiPortici);
        assertThat(repository.contaCodaBanco(creata)).isEqualTo(2);

        var perMisura = new FiltroRichieste(null, List.of(new Corrispondenze(Set.of(m02), Set.of(), Set.of(), Set.of())), false);
        assertThat(repository.codaBanco(perMisura, TUTTO)).extracting(r -> r.id()).containsExactly(presaM02, altruiPortici);

        var perOptOComune = new FiltroRichieste(null,
                List.of(new Corrispondenze(Set.of(), Set.of(titolare.accountId()), Set.of("portici"), Set.of())), false);
        assertThat(repository.codaBanco(perOptOComune, TUTTO)).extracting(r -> r.id())
                .containsExactly(creataM01, presaM02, altruiPortici);

        var combinati = new FiltroRichieste(StatoRichiesta.CREATA,
                List.of(new Corrispondenze(Set.of(m02), Set.of(), Set.of(), Set.of())), true);
        assertThat(repository.codaBanco(combinati, TUTTO)).extracting(r -> r.id()).containsExactly(altruiPortici);
        assertThat(repository.cercaPerTitolare(titolare.accountId(), perMisura, TUTTO)).extracting(r -> r.id())
                .containsExactly(presaM02);
        assertThat(repository.contaPerTitolare(titolare.accountId(), perMisura)).isEqualTo(1);

        var misuraEComune = new FiltroRichieste(null, List.of(new Corrispondenze(Set.of(m02), Set.of(), Set.of(), Set.of()),
                new Corrispondenze(Set.of(), Set.of(), Set.of("portici"), Set.of())), false);
        assertThat(repository.codaBanco(misuraEComune, TUTTO)).extracting(r -> r.id())
                .as("ogni parola deve trovare un riferimento della stessa richiesta").containsExactly(altruiPortici);
        assertThat(repository.contaCodaBanco(misuraEComune)).isEqualTo(1);
    }

    @Test
    @DisplayName("Una parola che corrisponde a uno stato si combina con le altre parole e con il filtro di stato")
    void paroleDegliStati() {
        Instant base = Instant.parse("2026-11-10T09:00:00Z");
        long m02 = dati.misura("M02");
        UUID creataM01 = dati.richiesta(titolare.accountId(), m01, "napoli", "CREATA", base);
        UUID presaM02 = dati.richiesta(titolare.accountId(), m02, "napoli", "PRESA_IN_CARICO", base.plusSeconds(1));
        UUID creataM02 = dati.richiesta(titolare.accountId(), m02, "napoli", "CREATA", base.plusSeconds(2));
        var creata = new Corrispondenze(Set.of(), Set.of(), Set.of(), Set.of(StatoRichiesta.CREATA));
        var misuraM02 = new Corrispondenze(Set.of(m02), Set.of(), Set.of(), Set.of());

        var soloStato = new FiltroRichieste(null, List.of(creata), false);
        assertThat(repository.cercaPerTitolare(titolare.accountId(), soloStato, TUTTO)).extracting(r -> r.id())
                .containsExactly(creataM01, creataM02);

        var misuraOStato = new FiltroRichieste(null,
                List.of(new Corrispondenze(Set.of(m01), Set.of(), Set.of(), Set.of(StatoRichiesta.PRESA_IN_CARICO))),
                false);
        assertThat(repository.cercaPerTitolare(titolare.accountId(), misuraOStato, TUTTO)).extracting(r -> r.id())
                .as("una parola trova la misura oppure lo stato").containsExactly(creataM01, presaM02);

        var misuraEStato = new FiltroRichieste(null, List.of(misuraM02, creata), false);
        assertThat(repository.cercaPerTitolare(titolare.accountId(), misuraEStato, TUTTO)).extracting(r -> r.id())
                .as("ogni parola deve trovare la stessa richiesta").containsExactly(creataM02);
        assertThat(repository.contaPerTitolare(titolare.accountId(), misuraEStato)).isEqualTo(1);
        assertThat(repository.codaBanco(misuraEStato, TUTTO)).extracting(r -> r.id()).containsExactly(creataM02);
        assertThat(repository.contaCodaBanco(misuraEStato)).isEqualTo(1);

        var conFiltro = new FiltroRichieste(StatoRichiesta.CREATA, List.of(misuraM02, creata), false);
        assertThat(repository.cercaPerTitolare(titolare.accountId(), conFiltro, TUTTO)).extracting(r -> r.id())
                .containsExactly(creataM02);
        var filtroDiverso = new FiltroRichieste(StatoRichiesta.PRESA_IN_CARICO, List.of(creata), false);
        assertThat(repository.cercaPerTitolare(titolare.accountId(), filtroDiverso, TUTTO)).isEmpty();
        assertThat(repository.contaPerTitolare(titolare.accountId(), filtroDiverso)).isZero();
    }

    @Test
    @DisplayName("I conteggi per stato coprono tutta la coda, anche gli stati senza richieste")
    void conteggiPerStato() {
        Instant base = Instant.parse("2026-11-10T09:00:00Z");
        dati.richiesta(titolare.accountId(), m01, "napoli", "CREATA", base);
        dati.richiesta(titolare.accountId(), m01, "napoli", "CREATA", base.plusSeconds(1));
        dati.richiesta(titolare.accountId(), m01, "napoli", "IN_PROGRAMMAZIONE", base.plusSeconds(2));
        dati.richiesta(titolare.accountId(), m01, "napoli", "ANNULLATA", base.plusSeconds(3));

        assertThat(repository.contaCodaPerStato()).containsExactlyInAnyOrderEntriesOf(Map.of(
                StatoRichiesta.CREATA, 2L, StatoRichiesta.PRESA_IN_CARICO, 0L, StatoRichiesta.IN_PROGRAMMAZIONE, 1L));
    }

    @Test
    @DisplayName("La transizione si salva solo dallo stato da cui è stata calcolata")
    void aggiornaConStatoAtteso() {
        UUID id = dati.richiesta(titolare.accountId(), m01, "napoli", "CREATA", Instant.parse("2026-11-10T09:00:00Z"));
        var transazione = new TransactionTemplate(transazioni);

        Boolean daStatoErrato = transazione.execute(stato -> {
            var richiesta = repository.cercaPerAggiornamento(id).orElseThrow();
            return repository.aggiorna(StatoRichiesta.PRESA_IN_CARICO, richiesta.prendiInCarico(), ORIGINE);
        });
        assertThat(daStatoErrato).as("stato atteso diverso da quello salvato").isFalse();
        assertThat(statoSalvato(id)).isEqualTo("CREATA");

        Boolean soloLaPrima = transazione.execute(stato -> {
            var richiesta = repository.cercaPerAggiornamento(id).orElseThrow();
            var presa = richiesta.prendiInCarico();
            boolean prima = repository.aggiorna(richiesta.stato(), presa, ORIGINE);
            // La stessa transizione ripetuta nella transazione parte da uno stato ormai superato.
            boolean ripetuta = repository.aggiorna(richiesta.stato(), presa, ORIGINE);
            return prima && !ripetuta;
        });
        assertThat(soloLaPrima).isTrue();
        assertThat(statoSalvato(id)).isEqualTo("PRESA_IN_CARICO");
    }

    private String statoSalvato(UUID id) {
        return jdbc.queryForObject("select stato from richieste where id = ?", String.class, id);
    }

    private Map<String, Object> rigaPerInvio(UUID riferimento) {
        return jdbc.queryForMap("select * from richieste where titolare_id = ? and riferimento_invio = ?",
                titolare.accountId(), riferimento);
    }

    private void richiestaConId(UUID id, UUID titolareRichiesta, String stato, Instant inviataIl) {
        jdbc.update("""
                insert into richieste (id, titolare_id, misura_id, comune_codice, tipo_destinatario, inviata_il, stato)
                values (?, ?, ?, 'napoli', 'PERSONA', ?, ?)
                """, id, titolareRichiesta, m01, Timestamp.from(inviataIl), stato);
    }

    private static List<Object> inParallelo(List<Callable<Object>> comandi) throws Exception {
        var barriera = new CyclicBarrier(comandi.size());
        ExecutorService pool = Executors.newFixedThreadPool(comandi.size());
        try {
            List<Future<Object>> futuri = new ArrayList<>();
            for (Callable<Object> comando : comandi) {
                Callable<Object> sincronizzato = () -> {
                    barriera.await(30, TimeUnit.SECONDS);
                    try {
                        return comando.call();
                    } catch (RuntimeException ex) {
                        return ex;
                    }
                };
                futuri.add(pool.submit(sincronizzato));
            }
            List<Object> esiti = new ArrayList<>();
            for (Future<Object> futuro : futuri) {
                esiti.add(futuro.get(60, TimeUnit.SECONDS));
            }
            return esiti;
        } finally {
            pool.shutdownNow();
        }
    }
}
