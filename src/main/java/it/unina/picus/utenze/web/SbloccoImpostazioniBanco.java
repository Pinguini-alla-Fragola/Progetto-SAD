package it.unina.picus.utenze.web;

import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.util.WebUtils;

import it.unina.picus.shared.SbloccoImpostazioni;
import it.unina.picus.utenze.interno.applicazione.ConfermaPasskey;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/**
 * Sblocco delle impostazioni del Banco, una volta per ogni apertura.
 *
 * <p>La protezione è attiva solo con la password delle impostazioni configurata ({@link PasswordImpostazioni}).
 * Si sblocca con quella password o con una passkey dell'account ({@link ConfermaPasskey}). Ogni sblocco crea una chiave
 * casuale che vale per l'account che l'ha ottenuta e per una sola apertura: la pagina la tiene in memoria e la manda
 * nell'intestazione {@value SbloccoImpostazioni#INTESTAZIONE}. La sessione ne conserva solo l'impronta. Uscendo dalle
 * impostazioni la pagina la dimentica e chiede di annullarla; ricaricando la pagina, o da un'altra scheda, la chiave
 * non c'è e serve un nuovo sblocco. Un nuovo sblocco sostituisce la chiave precedente. Ogni sblocco cambia
 * l'identificativo della sessione, come l'accesso. Sblocco e chiusura passano dal mutex della sessione, come la sfida
 * delle passkey ({@link SfidaInSessione}): una chiusura con la chiave vecchia non toglie lo sblocco che la sostituisce.</p>
 */
@Component
class SbloccoImpostazioniBanco implements SbloccoImpostazioni {

    /** Attributo di sessione con account e impronta della chiave dello sblocco. */
    static final String ATTRIBUTO = SbloccoImpostazioniBanco.class.getName() + ".sblocco";
    /** Una chiave è di 32 byte casuali in Base64 URL: 43 caratteri. Intestazioni più lunghe non sono chiavi. */
    static final int LUNGHEZZA_CHIAVE = 43;

    private static final SecureRandom CASUALE = new SecureRandom();

    private final PasswordImpostazioni password;
    private final Predicate<UUID> conPasskey;

    @Autowired
    SbloccoImpostazioniBanco(PasswordImpostazioni password, ConfermaPasskey passkey) {
        this(password, passkey::disponibile);
    }

    /** Sblocco con la sola password delle impostazioni: nessun account ha passkey. */
    SbloccoImpostazioniBanco(PasswordImpostazioni password) {
        this(password, account -> false);
    }

    private SbloccoImpostazioniBanco(PasswordImpostazioni password, Predicate<UUID> conPasskey) {
        this.password = password;
        this.conPasskey = conPasskey;
    }

    /** Account e impronta SHA-256 della chiave dello sblocco, in Base64. */
    record Sblocco(String account, String impronta) implements Serializable {
    }

    /**
     * Stato dello sblocco per l'interfaccia.
     *
     * @param protezioneAttiva se le impostazioni chiedono la conferma d'identità
     * @param sbloccate se la richiesta può usare le impostazioni adesso
     * @param passkey se l'account della sessione può sbloccare anche con una sua passkey
     */
    record StatoSblocco(boolean protezioneAttiva, boolean sbloccate, boolean passkey) {
    }

    /**
     * Chiave di uno sblocco riuscito: la pagina la manda con le richieste alle impostazioni finché resta in quella
     * sezione.
     *
     * @param chiave valore dell'intestazione {@value SbloccoImpostazioni#INTESTAZIONE}
     */
    record ChiaveSblocco(String chiave) {
        @Override
        public String toString() {
            return "ChiaveSblocco[chiave=***]";
        }
    }

    boolean protezioneAttiva() {
        return password.configurata();
    }

    @Override
    public boolean consente(HttpServletRequest richiesta) {
        return !protezioneAttiva() || sbloccoDellaRichiesta(richiesta).isPresent();
    }

    /**
     * Stato dello sblocco per la richiesta.
     *
     * @param richiesta richiesta dell'account Banco
     * @return protezione, sblocco della richiesta e disponibilità della passkey
     */
    StatoSblocco stato(HttpServletRequest richiesta) {
        boolean attiva = protezioneAttiva();
        boolean passkey = attiva && accountAutenticato().map(SbloccoImpostazioniBanco::uuid)
                .filter(conPasskey).isPresent();
        return new StatoSblocco(attiva, consente(richiesta), passkey);
    }

    /**
     * Sblocca le impostazioni per l'account della sessione dopo una conferma d'identità riuscita.
     *
     * @param richiesta richiesta dell'account Banco appena verificato
     * @return la chiave del nuovo sblocco, che sostituisce quella precedente
     */
    ChiaveSblocco sblocca(HttpServletRequest richiesta) {
        String account = accountAutenticato()
                .orElseThrow(() -> new IllegalStateException("Sblocco senza account autenticato"));
        HttpSession sessione = richiesta.getSession();
        synchronized (WebUtils.getSessionMutex(sessione)) {
            // Il livello di accesso cambia: nuovo identificativo di sessione, gli attributi restano.
            richiesta.changeSessionId();
            byte[] casuali = new byte[32];
            CASUALE.nextBytes(casuali);
            String chiave = Base64.getUrlEncoder().withoutPadding().encodeToString(casuali);
            sessione.setAttribute(ATTRIBUTO, new Sblocco(account, impronta(chiave)));
            return new ChiaveSblocco(chiave);
        }
    }

    /**
     * Richiude le impostazioni aperte con la chiave della richiesta. Una chiave già sostituita da un altro sblocco, per
     * esempio da un'altra scheda, non tocca lo sblocco in corso: confronto e rimozione avvengono sotto lo stesso mutex
     * della sostituzione, così uno sblocco non arriva tra i due.
     *
     * @param richiesta richiesta dell'account Banco
     */
    void blocca(HttpServletRequest richiesta) {
        HttpSession sessione = richiesta.getSession(false);
        if (sessione == null) {
            return;
        }
        synchronized (WebUtils.getSessionMutex(sessione)) {
            if (sbloccoDellaRichiesta(richiesta).isPresent()) {
                sessione.removeAttribute(ATTRIBUTO);
            }
        }
    }

    /** Lo sblocco della sessione, se la richiesta ne porta la chiave. Il confronto non dipende dalla chiave scritta. */
    private static Optional<Sblocco> sbloccoDellaRichiesta(HttpServletRequest richiesta) {
        String chiave = richiesta.getHeader(INTESTAZIONE);
        if (chiave == null || chiave.length() != LUNGHEZZA_CHIAVE) {
            return Optional.empty();
        }
        byte[] attesa = ascii(impronta(chiave));
        return sbloccoDellaSessione(richiesta)
                .filter(sblocco -> MessageDigest.isEqual(attesa, ascii(sblocco.impronta())));
    }

    /** Lo sblocco conservato nella sessione, se è dell'account autenticato. */
    private static Optional<Sblocco> sbloccoDellaSessione(HttpServletRequest richiesta) {
        HttpSession sessione = richiesta.getSession(false);
        Object attributo = sessione == null ? null : sessione.getAttribute(ATTRIBUTO);
        if (!(attributo instanceof Sblocco sblocco)) {
            return Optional.empty();
        }
        return accountAutenticato().filter(sblocco.account()::equals).map(account -> sblocco);
    }

    private static byte[] ascii(String testo) {
        return testo.getBytes(StandardCharsets.US_ASCII);
    }

    private static String impronta(String chiave) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(ascii(chiave));
            return Base64.getEncoder().encodeToString(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 non disponibile", e);
        }
    }

    /** Il nome dell'autenticazione è l'identificativo dell'account; un nome diverso non ha passkey. */
    private static UUID uuid(String nome) {
        try {
            return UUID.fromString(nome);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static Optional<String> accountAutenticato() {
        Authentication autenticazione = SecurityContextHolder.getContext().getAuthentication();
        if (autenticazione == null || !autenticazione.isAuthenticated()) {
            return Optional.empty();
        }
        return Optional.ofNullable(autenticazione.getName());
    }
}
