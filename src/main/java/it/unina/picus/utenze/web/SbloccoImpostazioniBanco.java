package it.unina.picus.utenze.web;

import java.io.Serializable;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import it.unina.picus.shared.SbloccoImpostazioni;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/**
 * Sblocco delle impostazioni del Banco conservato nella sessione HTTP.
 *
 * <p>La protezione è attiva solo con la password delle impostazioni configurata ({@link PasswordImpostazioni}).
 * Lo sblocco vale per l'account che l'ha ottenuto e si richiude dopo {@code picus.utenze.impostazioni-banco.inattivita}
 * senza richieste alle impostazioni, con il pulsante «Blocca» o con la fine della sessione. Ogni sblocco cambia
 * l'identificativo della sessione, come l'accesso.</p>
 */
@Component
class SbloccoImpostazioniBanco implements SbloccoImpostazioni {

    /** Attributo di sessione con account e scadenza dello sblocco. */
    static final String ATTRIBUTO = SbloccoImpostazioniBanco.class.getName() + ".sblocco";

    private final PasswordImpostazioni password;
    private final Clock clock;
    private final Duration inattivita;

    SbloccoImpostazioniBanco(PasswordImpostazioni password, Clock clock,
            @Value("${picus.utenze.impostazioni-banco.inattivita}") Duration inattivita) {
        if (inattivita.isNegative() || inattivita.isZero()) {
            throw new IllegalStateException("picus.utenze.impostazioni-banco.inattivita deve essere positiva");
        }
        this.password = password;
        this.clock = clock;
        this.inattivita = inattivita;
    }

    /** Account e istante oltre il quale lo sblocco non vale più. */
    record Sblocco(String account, Instant scadenza) implements Serializable {
    }

    /**
     * Stato dello sblocco per l'interfaccia.
     *
     * @param protezioneAttiva se le impostazioni chiedono la conferma d'identità
     * @param sbloccate se la sessione può usare le impostazioni adesso
     * @param scadenza istante in cui lo sblocco scade senza altre richieste, {@code null} se bloccate o senza protezione
     * @param minutiInattivita minuti senza richieste dopo cui le impostazioni si richiudono
     */
    record StatoSblocco(boolean protezioneAttiva, boolean sbloccate, Instant scadenza, long minutiInattivita) {
    }

    boolean protezioneAttiva() {
        return password.configurata();
    }

    Duration inattivita() {
        return inattivita;
    }

    @Override
    public boolean consente(HttpServletRequest richiesta) {
        if (!protezioneAttiva()) {
            return true;
        }
        Optional<String> account = accountAutenticato();
        HttpSession sessione = richiesta.getSession(false);
        if (account.isEmpty() || sessione == null || valido(sessione, account.get()).isEmpty()) {
            return false;
        }
        sessione.setAttribute(ATTRIBUTO, new Sblocco(account.get(), clock.instant().plus(inattivita)));
        return true;
    }

    /**
     * Stato dello sblocco della sessione, senza rinnovarlo.
     *
     * @param richiesta richiesta dell'account Banco
     * @return protezione, sblocco, scadenza e minuti di inattività
     */
    StatoSblocco stato(HttpServletRequest richiesta) {
        boolean attiva = protezioneAttiva();
        Instant scadenza = attiva ? scadenza(richiesta).orElse(null) : null;
        return new StatoSblocco(attiva, !attiva || scadenza != null, scadenza, inattivita.toMinutes());
    }

    /**
     * Scadenza dello sblocco della sessione, senza rinnovarlo.
     *
     * @param richiesta richiesta dell'account Banco
     * @return istante di scadenza, vuoto se le impostazioni sono bloccate
     */
    Optional<Instant> scadenza(HttpServletRequest richiesta) {
        HttpSession sessione = richiesta.getSession(false);
        Optional<String> account = accountAutenticato();
        if (sessione == null || account.isEmpty()) {
            return Optional.empty();
        }
        return valido(sessione, account.get()).map(Sblocco::scadenza);
    }

    /**
     * Sblocca le impostazioni per l'account della sessione dopo una conferma d'identità riuscita.
     *
     * @param richiesta richiesta dell'account Banco appena verificato
     * @return scadenza del nuovo sblocco
     */
    Instant sblocca(HttpServletRequest richiesta) {
        String account = accountAutenticato()
                .orElseThrow(() -> new IllegalStateException("Sblocco senza account autenticato"));
        // Il livello di accesso cambia: nuovo identificativo di sessione, gli attributi restano.
        richiesta.getSession();
        richiesta.changeSessionId();
        Instant scadenza = clock.instant().plus(inattivita);
        richiesta.getSession().setAttribute(ATTRIBUTO, new Sblocco(account, scadenza));
        return scadenza;
    }

    /**
     * Richiude subito le impostazioni della sessione.
     *
     * @param richiesta richiesta dell'account Banco
     */
    void blocca(HttpServletRequest richiesta) {
        HttpSession sessione = richiesta.getSession(false);
        if (sessione != null) {
            sessione.removeAttribute(ATTRIBUTO);
        }
    }

    private Optional<Sblocco> valido(HttpSession sessione, String account) {
        if (sessione.getAttribute(ATTRIBUTO) instanceof Sblocco sblocco
                && sblocco.account().equals(account) && clock.instant().isBefore(sblocco.scadenza())) {
            return Optional.of(sblocco);
        }
        return Optional.empty();
    }

    private static Optional<String> accountAutenticato() {
        Authentication autenticazione = SecurityContextHolder.getContext().getAuthentication();
        if (autenticazione == null || !autenticazione.isAuthenticated()) {
            return Optional.empty();
        }
        return Optional.ofNullable(autenticazione.getName());
    }
}
