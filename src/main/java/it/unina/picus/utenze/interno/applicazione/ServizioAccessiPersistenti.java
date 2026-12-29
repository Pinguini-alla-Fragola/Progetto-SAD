package it.unina.picus.utenze.interno.applicazione;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzaRevocata;
import it.unina.picus.utenze.interno.applicazione.AutenticazioneUtenze.AccessoVerificato;
import it.unina.picus.utenze.interno.dominio.ArchivioDispositivi;
import it.unina.picus.utenze.interno.dominio.DispositivoConnesso;

/**
 * Dispositivi su cui gli utenti restano connessi (#532, OWASP Session Management): segreto casuale di 256 bit, solo
 * l'impronta SHA-256 nel database, rotazione a ogni ripristino e revoca lato server.
 *
 * <p>Un segreto che non è né quello corrente né quello appena sostituito fa dimenticare il dispositivo: può essere un
 * cookie copiato e già usato da altri. Il segreto appena sostituito vale ancora per {@link #TOLLERANZA_ROTAZIONE}, per
 * le richieste partite insieme a quella che lo ha ruotato (più schede riaperte insieme); in quel caso il cookie non
 * cambia di nuovo.</p>
 */
@Service
class ServizioAccessiPersistenti implements AccessiPersistenti {

    private static final Logger LOG = LoggerFactory.getLogger(ServizioAccessiPersistenti.class);

    /** Quanto vale ancora il segreto appena sostituito. */
    static final Duration TOLLERANZA_ROTAZIONE = Duration.ofSeconds(30);

    private static final char SEPARATORE = '.';

    private final ArchivioDispositivi dispositivi;
    private final AutenticazioneUtenze accounts;
    private final Clock clock;
    private final Duration durata;

    ServizioAccessiPersistenti(ArchivioDispositivi dispositivi, AutenticazioneUtenze accounts, Clock clock,
            @Value("${picus.utenze.resta-connesso.durata}") Duration durata) {
        if (durata.isNegative() || durata.isZero()) {
            throw new IllegalArgumentException("picus.utenze.resta-connesso.durata deve essere positiva");
        }
        this.dispositivi = dispositivi;
        this.accounts = accounts;
        this.clock = clock;
        this.durata = durata;
    }

    @Override
    public Duration durata() {
        return durata;
    }

    @Override
    @Transactional
    public String emetti(AccessoVerificato accesso) {
        UUID accountId = accesso.identita().accountId();
        Instant ora = clock.instant();
        // Ogni nuova emissione toglie i dispositivi dell'account che non potrebbero più ripristinare l'accesso.
        dispositivi.dimenticaNonPiuValidi(accountId, accesso.versioneCredenziali(), ora);
        String segreto = TokenMonouso.genera();
        var nuovo = DispositivoConnesso.nuovo(accountId, TokenMonouso.impronta(segreto), accesso.versioneCredenziali(),
                ora, durata);
        dispositivi.registra(nuovo);
        return valore(nuovo.id(), segreto);
    }

    @Override
    @Transactional
    public Optional<Ripristino> ripristina(String valore) {
        Optional<Cookie> letto = Cookie.leggi(valore);
        if (letto.isEmpty()) {
            return Optional.empty();
        }
        Cookie cookie = letto.get();
        DispositivoConnesso dispositivo = dispositivi.bloccaPerAggiornare(cookie.id()).orElse(null);
        if (dispositivo == null) {
            return Optional.empty();
        }
        Instant ora = clock.instant();
        String impronta = TokenMonouso.impronta(cookie.segreto());
        boolean corrente = uguali(impronta, dispositivo.impronta());
        boolean appenaSostituito = !corrente && appenaSostituito(dispositivo, impronta, ora);
        if (!corrente && !appenaSostituito) {
            LOG.warn("Ripristino dell'accesso con un segreto non più valido: dispositivo dimenticato (account={})",
                    dispositivo.accountId());
            dispositivi.dimentica(dispositivo);
            return Optional.empty();
        }
        // Account attivo e stesse credenziali dell'emissione, come per una sessione aperta (ADR-008).
        var identita = dispositivo.scaduto(ora) ? Optional.<IdentitaAutenticata>empty()
                : accounts.verificaAccountSessione(dispositivo.accountId(), dispositivo.versioneCredenziali());
        if (identita.isEmpty()) {
            dispositivi.dimentica(dispositivo);
            return Optional.empty();
        }
        var accesso = new AccessoVerificato(identita.get(), dispositivo.versioneCredenziali());
        if (appenaSostituito) {
            return Optional.of(new Ripristino(accesso, Optional.empty()));
        }
        String segreto = TokenMonouso.genera();
        dispositivi.aggiorna(dispositivo.ruotato(TokenMonouso.impronta(segreto), ora, durata));
        return Optional.of(new Ripristino(accesso, Optional.of(valore(dispositivo.id(), segreto))));
    }

    @Override
    @Transactional
    public void revoca(String valore) {
        Cookie.leggi(valore).flatMap(cookie -> dispositivi.bloccaPerAggiornare(cookie.id())
                        .filter(dispositivo -> segretoValido(dispositivo, cookie, clock.instant())))
                .ifPresent(dispositivi::dimentica);
    }

    @Override
    @Transactional
    public void riallinea(String valore, UUID accountId, long versionePrecedente, long nuovaVersione) {
        Instant ora = clock.instant();
        Cookie.leggi(valore).flatMap(cookie -> dispositivi.bloccaPerAggiornare(cookie.id())
                        .filter(dispositivo -> dispositivo.accountId().equals(accountId))
                        .filter(dispositivo -> dispositivo.versioneCredenziali() == versionePrecedente)
                        .filter(dispositivo -> segretoValido(dispositivo, cookie, ora)))
                .ifPresent(dispositivo -> dispositivi.aggiorna(dispositivo.riallineato(nuovaVersione)));
    }

    @Override
    @Transactional
    public void dimentica(UUID dispositivo) {
        dispositivi.dimentica(dispositivo);
    }

    @Override
    public Optional<UUID> dispositivo(String valore) {
        return Cookie.leggi(valore).map(Cookie::id);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean connesso(UUID dispositivo, UUID accountId) {
        return dispositivi.esiste(dispositivo, accountId);
    }

    /** Nella stessa transazione della revoca: l'account revocato non ha più dispositivi connessi. */
    @EventListener
    void utenzaRevocata(UtenzaRevocata evento) {
        dispositivi.dimenticaTuttiDellAccount(evento.accountId());
    }

    /** La prima volta qualche minuto dopo l'avvio, poi una volta al giorno. */
    @Scheduled(fixedDelayString = "${picus.utenze.resta-connesso.pulizia:P1D}", initialDelayString = "PT15M")
    @Transactional
    void eliminaScaduti() {
        int eliminati = dispositivi.dimenticaScaduti(clock.instant());
        if (eliminati > 0) {
            LOG.info("Resta connesso: {} dispositivi scaduti dimenticati", eliminati);
        }
    }

    private static boolean segretoValido(DispositivoConnesso dispositivo, Cookie cookie, Instant ora) {
        String impronta = TokenMonouso.impronta(cookie.segreto());
        return uguali(impronta, dispositivo.impronta()) || appenaSostituito(dispositivo, impronta, ora);
    }

    private static boolean appenaSostituito(DispositivoConnesso dispositivo, String impronta, Instant ora) {
        return dispositivo.improntaPrecedente() != null && dispositivo.ruotatoIl() != null
                && !ora.isAfter(dispositivo.ruotatoIl().plus(TOLLERANZA_ROTAZIONE))
                && uguali(impronta, dispositivo.improntaPrecedente());
    }

    /** Confronto in tempo costante: il tempo di risposta non dice quanti caratteri dell'impronta coincidono. */
    private static boolean uguali(String una, String altra) {
        return MessageDigest.isEqual(una.getBytes(StandardCharsets.US_ASCII), altra.getBytes(StandardCharsets.US_ASCII));
    }

    private static String valore(UUID id, String segreto) {
        return id + String.valueOf(SEPARATORE) + segreto;
    }

    /** Identificativo e segreto letti dal cookie. */
    private record Cookie(UUID id, String segreto) {

        /** Lunghezza del segreto in base64url senza riempimento: 32 byte. */
        private static final int LUNGHEZZA_SEGRETO = 43;

        static Optional<Cookie> leggi(String valore) {
            if (valore == null) {
                return Optional.empty();
            }
            int separatore = valore.indexOf(SEPARATORE);
            if (separatore < 0 || valore.length() - separatore - 1 != LUNGHEZZA_SEGRETO) {
                return Optional.empty();
            }
            String segreto = valore.substring(separatore + 1);
            if (!segreto.chars().allMatch(Cookie::base64Url)) {
                return Optional.empty();
            }
            try {
                return Optional.of(new Cookie(UUID.fromString(valore.substring(0, separatore)), segreto));
            } catch (IllegalArgumentException illeggibile) {
                return Optional.empty();
            }
        }

        private static boolean base64Url(int carattere) {
            return carattere >= 'A' && carattere <= 'Z' || carattere >= 'a' && carattere <= 'z'
                    || carattere >= '0' && carattere <= '9' || carattere == '-' || carattere == '_';
        }

        @Override
        public String toString() {
            return "Cookie[id=" + id + ", segreto=***]";
        }
    }
}
