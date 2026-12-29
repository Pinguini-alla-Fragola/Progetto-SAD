package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzaRevocata;
import it.unina.picus.utenze.interno.applicazione.AutenticazioneUtenze.AccessoVerificato;
import it.unina.picus.utenze.interno.dominio.ArchivioDispositivi;
import it.unina.picus.utenze.interno.dominio.DispositivoConnesso;

/*
Regole del dispositivo connesso (#533) senza database: archivio in memoria e account sempre attivi con la versione 3.
Tecniche: valori limite sulla durata e sulla tolleranza della rotazione, classi di equivalenza sui cookie presentati.
*/
@DisplayName("Resta connesso: emissione, rotazione, revoca e pulizia del dispositivo (#533)")
@Tag("task-535")
@Tag("unit")
class ServizioAccessiPersistentiTest {

    private static final Duration TRENTA_GIORNI = Duration.ofDays(30);
    private static final long VERSIONE = 3;

    private final UUID account = UUID.randomUUID();
    private final ArchivioInMemoria archivio = new ArchivioInMemoria();
    private Instant ora = Instant.parse("2026-12-11T10:00:00Z");
    private ServizioAccessiPersistenti servizio;

    @BeforeEach
    void prepara() {
        servizio = new ServizioAccessiPersistenti(archivio, new AccountAttivi(), orologio(), TRENTA_GIORNI);
    }

    @ParameterizedTest(name = "durata {0}: rifiutata all'avvio")
    @ValueSource(strings = {"PT0S", "-P1D"})
    void durataNonPositiva(String durata) {
        assertThatThrownBy(
                () -> new ServizioAccessiPersistenti(archivio, new AccountAttivi(), orologio(), Duration.parse(durata)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Il ripristino ruota il segreto e porta la scadenza a 30 giorni dall'ultimo utilizzo")
    void rotazioneEScadenzaScorrevole() {
        String cookie = servizio.emetti(accesso());
        ora = ora.plus(Duration.ofDays(29));

        var ripristino = servizio.ripristina(cookie).orElseThrow();

        String nuovo = ripristino.nuovoValore().orElseThrow();
        assertThat(nuovo).isNotEqualTo(cookie);
        assertThat(archivio.unico().scadenza()).isEqualTo(ora.plus(TRENTA_GIORNI));
        assertThat(ripristino.accesso().identita().accountId()).isEqualTo(account);
        assertThat(ripristino.toString()).as("il segreto non va nei log")
                .doesNotContain(nuovo.substring(nuovo.indexOf('.') + 1));
    }

    @Test
    @DisplayName("Il segreto sostituito vale fino a 30 secondi dopo la rotazione, non oltre")
    void tolleranzaDellaRotazione() {
        String primo = servizio.emetti(accesso());
        servizio.ripristina(primo).orElseThrow();

        ora = ora.plus(ServizioAccessiPersistenti.TOLLERANZA_ROTAZIONE);
        assertThat(servizio.ripristina(primo).orElseThrow().nuovoValore()).isEmpty();

        ora = ora.plusMillis(1);
        assertThat(servizio.ripristina(primo)).isEmpty();
        assertThat(archivio.dispositivi).as("un segreto vecchio fa dimenticare il dispositivo").isEmpty();
    }

    @Test
    @DisplayName("All'ultimo istante prima della scadenza il dispositivo vale, alla scadenza no")
    void limiteDellaScadenza() {
        String cookie = servizio.emetti(accesso());
        ora = ora.plus(TRENTA_GIORNI).minusMillis(1);
        String rinnovato = servizio.ripristina(cookie).orElseThrow().nuovoValore().orElseThrow();

        ora = ora.plus(TRENTA_GIORNI);
        assertThat(servizio.ripristina(rinnovato)).isEmpty();
        assertThat(archivio.dispositivi).isEmpty();
    }

    @Test
    @DisplayName("Al trentesimo giorno scade solo il dispositivo rimasto inattivo")
    void ilRinnovoRiguardaIlSoloDispositivoUsato() {
        String telefono = servizio.emetti(accesso());
        String computer = servizio.emetti(accesso());
        Instant scadenzaIniziale = ora.plus(TRENTA_GIORNI);
        ora = scadenzaIniziale.minusSeconds(1);
        String rinnovato = servizio.ripristina(telefono).orElseThrow().nuovoValore().orElseThrow();

        ora = scadenzaIniziale;

        assertThat(servizio.ripristina(computer)).as("computer inattivo da 30 giorni").isEmpty();
        assertThat(servizio.ripristina(rinnovato)).as("telefono usato un secondo fa").isPresent();
    }

    @Test
    @DisplayName("La revoca con un segreto sbagliato non tocca il dispositivo; con quello giusto lo dimentica")
    void revoca() {
        String cookie = servizio.emetti(accesso());
        String id = cookie.substring(0, cookie.indexOf('.'));

        servizio.revoca(id + "." + "B".repeat(43));
        servizio.revoca(null);
        servizio.revoca("illeggibile");
        assertThat(archivio.dispositivi.size()).isEqualTo(1);

        servizio.revoca(cookie);
        assertThat(archivio.dispositivi).isEmpty();
    }

    @Test
    @DisplayName("Il riallineamento vale solo per l'account e la versione della sessione")
    void riallineamento() {
        String cookie = servizio.emetti(accesso());

        servizio.riallinea(cookie, UUID.randomUUID(), VERSIONE, VERSIONE + 1);
        servizio.riallinea(cookie, account, VERSIONE - 1, VERSIONE + 1);
        assertThat(archivio.unico().versioneCredenziali()).isEqualTo(VERSIONE);

        servizio.riallinea(cookie, account, VERSIONE, VERSIONE + 1);
        assertThat(archivio.unico().versioneCredenziali()).isEqualTo(VERSIONE + 1);
        assertThat(servizio.ripristina(cookie)).as("l'account è ancora alla versione 3: il dispositivo non vale")
                .isEmpty();
    }

    @Test
    @DisplayName("Una nuova emissione dimentica i dispositivi dell'account scaduti o con credenziali vecchie")
    void emissionePulisce() {
        servizio.emetti(new AccessoVerificato(identita(), VERSIONE - 1));
        ora = ora.plus(TRENTA_GIORNI);
        servizio.emetti(accesso());
        servizio.emetti(accesso());

        assertThat(archivio.dispositivi.size()).as("resta solo chi ha le credenziali correnti").isEqualTo(2);
        assertThat(archivio.dispositivi.values()).allMatch(d -> d.versioneCredenziali() == VERSIONE);
        ora = ora.plus(TRENTA_GIORNI);
        servizio.emetti(accesso());
        assertThat(archivio.dispositivi.size()).as("anche quelli scaduti si dimenticano").isEqualTo(1);
    }

    @Test
    @DisplayName("La revoca dell'utenza e la pulizia giornaliera dimenticano i dispositivi")
    void revocaEPulizia() {
        servizio.emetti(accesso());
        servizio.utenzaRevocata(new UtenzaRevocata(account, RuoloUtente.OPT));
        assertThat(archivio.dispositivi).isEmpty();

        servizio.emetti(accesso());
        servizio.eliminaScaduti();
        assertThat(archivio.dispositivi.size()).as("un dispositivo valido resta").isEqualTo(1);
        ora = ora.plus(TRENTA_GIORNI);
        servizio.eliminaScaduti();
        assertThat(archivio.dispositivi).isEmpty();
    }

    private AccessoVerificato accesso() {
        return new AccessoVerificato(identita(), VERSIONE);
    }

    private IdentitaAutenticata identita() {
        return new IdentitaAutenticata(account, RuoloUtente.OPT);
    }

    /** Orologio che legge il campo {@code ora} del test a ogni chiamata. */
    private Clock orologio() {
        return new Clock() {
            @Override
            public java.time.ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zona) {
                return this;
            }

            @Override
            public Instant instant() {
                return ora;
            }
        };
    }

    /** Account sempre attivi, alla versione {@value #VERSIONE}. */
    private static final class AccountAttivi implements AutenticazioneUtenze {

        @Override
        public Optional<AccessoVerificato> verificaAccesso(String email, String password) {
            return Optional.empty();
        }

        @Override
        public Optional<IdentitaAutenticata> verificaAccountSessione(UUID accountId, long versioneCredenziali) {
            return versioneCredenziali == VERSIONE
                    ? Optional.of(new IdentitaAutenticata(accountId, RuoloUtente.OPT)) : Optional.empty();
        }

        @Override
        public Optional<IdentitaAutenticata> verificaAccountAttivo(UUID accountId) {
            return Optional.of(new IdentitaAutenticata(accountId, RuoloUtente.OPT));
        }
    }

    private static final class ArchivioInMemoria implements ArchivioDispositivi {

        private final Map<UUID, DispositivoConnesso> dispositivi = new HashMap<>();

        DispositivoConnesso unico() {
            assertThat(dispositivi.size()).isEqualTo(1);
            return dispositivi.values().iterator().next();
        }

        @Override
        public void registra(DispositivoConnesso dispositivo) {
            dispositivi.put(dispositivo.id(), dispositivo);
        }

        @Override
        public Optional<DispositivoConnesso> bloccaPerAggiornare(UUID id) {
            return Optional.ofNullable(dispositivi.get(id));
        }

        @Override
        public void aggiorna(DispositivoConnesso dispositivo) {
            dispositivi.replace(dispositivo.id(), dispositivo);
        }

        @Override
        public void dimentica(DispositivoConnesso dispositivo) {
            dispositivi.remove(dispositivo.id());
        }

        @Override
        public void dimentica(UUID id) {
            dispositivi.remove(id);
        }

        @Override
        public boolean esiste(UUID id, UUID accountId) {
            DispositivoConnesso dispositivo = dispositivi.get(id);
            return dispositivo != null && dispositivo.accountId().equals(accountId);
        }

        @Override
        public void dimenticaTuttiDellAccount(UUID accountId) {
            dispositivi.values().removeIf(d -> d.accountId().equals(accountId));
        }

        @Override
        public void dimenticaNonPiuValidi(UUID accountId, long versioneCredenziali, Instant ora) {
            dispositivi.values().removeIf(d -> d.accountId().equals(accountId)
                    && (d.scaduto(ora) || d.versioneCredenziali() != versioneCredenziali));
        }

        @Override
        public int dimenticaScaduti(Instant ora) {
            int prima = dispositivi.size();
            dispositivi.values().removeIf(d -> d.scaduto(ora));
            return prima - dispositivi.size();
        }
    }
}
