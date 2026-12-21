package it.unina.picus.agenti.web;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.BearerTokenErrors;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.web.filter.OncePerRequestFilter;

import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.ServizioCollegamenti;
import it.unina.picus.agenti.interno.applicazione.ServizioImpostazioniAssistenti;
import it.unina.picus.agenti.interno.applicazione.StrumentiAssistenti;
import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.utenze.api.AccessiAssistentiApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Controlli di ogni chiamata autenticata all'endpoint MCP, dopo la verifica della firma del token. Il token dura dieci
 * minuti. Le copie di impostazioni e collegamenti durano al massimo due secondi.
 * <ol>
 *   <li>l'account resta nei limiti di chiamate, altrimenti {@code 429} con {@code Retry-After};</li>
 *   <li>il collegamento è ancora aperto e il client ancora ammesso dal Banco, altrimenti {@code 401};</li>
 *   <li>l'account è attivo con le stesse credenziali e lo stesso ruolo del consenso, altrimenti il collegamento si
 *       chiude e la risposta è {@code 401};</li>
 *   <li>il Banco tiene accesi gli assistenti del ruolo, altrimenti {@code 403};</li>
 *   <li>uno strumento di azione richiede il permesso delle azioni, altrimenti {@code 403 insufficient_scope}, così il
 *       client chiede all'utente di concederlo (step-up).</li>
 * </ol>
 * Una chiamata a uno strumento respinta qui o dal server MCP lascia la sua voce nel registro, senza il testo ricevuto.
 * Superati i controlli, la chiamata verificata passa al server MCP come attributo della richiesta.
 */
final class FiltroChiamateAssistenti extends OncePerRequestFilter {

    /** Corpo massimo di una richiesta all'endpoint MCP. */
    static final int DIMENSIONE_MASSIMA = 64 * 1024;

    private static final String CHIAMATA_STRUMENTO = "tools/call";
    private static final String PREFISSO_AMBITO = "SCOPE_";

    private final ServizioCollegamenti collegamenti;
    private final ServizioImpostazioniAssistenti impostazioni;
    private final StrumentiAssistenti strumenti;
    private final AccessiAssistentiApi accessi;
    private final LimitiChiamate<UUID> limiti;
    private final AuthenticationEntryPoint nonAutenticato;
    private final IndirizziAssistenti indirizzi;
    private final JsonMapper json;

    FiltroChiamateAssistenti(ServizioCollegamenti collegamenti, ServizioImpostazioniAssistenti impostazioni,
            StrumentiAssistenti strumenti, AccessiAssistentiApi accessi, LimitiChiamate<UUID> limiti,
            AuthenticationEntryPoint nonAutenticato, IndirizziAssistenti indirizzi, JsonMapper json) {
        this.collegamenti = collegamenti;
        this.impostazioni = impostazioni;
        this.strumenti = strumenti;
        this.accessi = accessi;
        this.limiti = limiti;
        this.nonAutenticato = nonAutenticato;
        this.indirizzi = indirizzi;
        this.json = json;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest richiesta, HttpServletResponse risposta, FilterChain catena)
            throws ServletException, IOException {
        Authentication autenticazione = SecurityContextHolder.getContext().getAuthentication();
        if (!(autenticazione instanceof JwtAuthenticationToken token)) {
            catena.doFilter(richiesta, risposta);
            return;
        }
        Optional<TokenLetto> letto = TokenLetto.da(token);
        if (letto.isEmpty()) {
            nonValido(richiesta, risposta, "Token non valido");
            return;
        }
        TokenLetto valido = letto.get();
        Optional<LimitiChiamate.Permesso> permesso = limiti.prenota(valido.account());
        if (permesso.isEmpty()) {
            risposta.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(limiti.attesaSecondi(valido.account())));
            errore(risposta, HttpStatus.TOO_MANY_REQUESTS, "troppe_chiamate",
                    "Troppe chiamate a PICUS: riprova tra poco.");
            return;
        }
        try {
            verificaChiamata(valido, richiesta, risposta, catena);
        } finally {
            permesso.get().rilascia();
        }
    }

    private void verificaChiamata(TokenLetto valido, HttpServletRequest richiesta, HttpServletResponse risposta,
            FilterChain catena) throws IOException, ServletException {
        if (!collegamentoAperto(valido) || !clientAmmesso(valido.clientId())) {
            nonValido(richiesta, risposta, "Collegamento chiuso: ricollega l'assistente a PICUS.");
            return;
        }
        Optional<IdentitaAutenticata> identita = accessi.verifica(valido.account(), valido.versione())
                .filter(verificata -> verificata.ruolo() == valido.ruolo());
        if (identita.isEmpty()) {
            collegamenti.revoca(valido.collegamento(), "account non più valido o password cambiata");
            nonValido(richiesta, risposta, "Account non più valido: ricollega l'assistente a PICUS.");
            return;
        }
        if (!impostazioni.attivi(valido.ruolo())) {
            errore(risposta, HttpStatus.FORBIDDEN, "assistenti_spenti",
                    "Il Banco Alimentare ha spento gli assistenti AI per questo ruolo.");
            return;
        }
        inoltra(valido, identita.get(), richiesta, risposta, catena);
    }

    private void inoltra(TokenLetto valido, IdentitaAutenticata identita, HttpServletRequest richiesta,
            HttpServletResponse risposta, FilterChain catena) throws IOException, ServletException {
        ChiamataAssistente chiamata = new ChiamataAssistente(identita, valido.collegamento(), valido.clientId(),
                valido.ambiti(), richiesta.getRemoteAddr());
        HttpServletRequest daServire = richiesta;
        if ("POST".equals(richiesta.getMethod())) {
            byte[] corpo = richiesta.getInputStream().readNBytes(DIMENSIONE_MASSIMA + 1);
            if (corpo.length > DIMENSIONE_MASSIMA) {
                risposta.sendError(HttpStatus.CONTENT_TOO_LARGE.value());
                return;
            }
            Optional<JsonNode> chiamato = strumentoChiamato(corpo);
            if (chiamato.isPresent()) {
                String nome = chiamato.get().asString(null);
                Optional<Ambito> richiesto = strumenti.ambitoDi(nome);
                if (richiesto.filter(Ambito.AZIONI::equals).isPresent() && !valido.ambiti().contains(Ambito.AZIONI)) {
                    strumenti.annotaRifiuto(chiamata, nome, HttpStatus.FORBIDDEN.value());
                    ambitoInsufficiente(risposta);
                    return;
                }
                if (respintoDalServer(richiesta, identita.ruolo(), nome, richiesto.isPresent())) {
                    strumenti.annotaRifiuto(chiamata, null, HttpStatus.NOT_FOUND.value());
                }
            }
            daServire = new CorpoGiaLetto(richiesta, corpo);
        }
        daServire.setAttribute(ServerMcp.ATTRIBUTO_CHIAMATA, chiamata);
        collegamenti.segnaUso(valido.collegamento());
        catena.doFilter(daServire, risposta);
    }

    private boolean collegamentoAperto(TokenLetto token) {
        return collegamenti.attivo(token.collegamento())
                .filter(collegamento -> collegamento.accountId().equals(token.account())
                        && collegamento.clientId().equals(token.clientId()))
                .isPresent();
    }

    private boolean clientAmmesso(String clientId) {
        try {
            return clientId != null && impostazioni.dominiAmmessi().contains(URI.create(clientId));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Il server MCP respinge da solo, senza lasciare voci nel registro, uno strumento che non trova. Il server
     * precedente trova anche gli strumenti degli altri ruoli: lì la voce la lascia l'esecuzione.
     */
    private boolean respintoDalServer(HttpServletRequest richiesta, RuoloUtente ruolo, String nome,
            boolean esistente) {
        return ServerMcp.moderna(richiesta) ? strumenti.trova(ruolo, nome).isEmpty() : !esistente;
    }

    /** {@return il nome indicato da un {@code tools/call}, come arriva; vuoto per gli altri messaggi} */
    private Optional<JsonNode> strumentoChiamato(byte[] corpo) {
        JsonNode messaggio;
        try {
            messaggio = json.readTree(corpo);
        } catch (JacksonException e) {
            return Optional.empty();
        }
        if (messaggio == null || !messaggio.isObject()
                || !CHIAMATA_STRUMENTO.equals(messaggio.path("method").asString(null))) {
            return Optional.empty();
        }
        return Optional.of(messaggio.path("params").path("name"));
    }

    private void nonValido(HttpServletRequest richiesta, HttpServletResponse risposta, String descrizione)
            throws IOException, ServletException {
        nonAutenticato.commence(richiesta, risposta,
                new OAuth2AuthenticationException(BearerTokenErrors.invalidToken(descrizione)));
    }

    private void ambitoInsufficiente(HttpServletResponse risposta) throws IOException {
        risposta.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"insufficient_scope\", scope=\""
                + Ambito.LETTURA.valore() + " " + Ambito.AZIONI.valore() + "\", resource_metadata=\""
                + indirizzi.metadatiRisorsa() + "\", error_description=\"Serve il permesso di preparare azioni.\"");
        errore(risposta, HttpStatus.FORBIDDEN, "insufficient_scope",
                "Per questo strumento serve il permesso di preparare azioni.");
    }

    private void errore(HttpServletResponse risposta, HttpStatus stato, String codice, String descrizione)
            throws IOException {
        risposta.setStatus(stato.value());
        risposta.setContentType(MediaType.APPLICATION_JSON_VALUE);
        risposta.setCharacterEncoding("UTF-8");
        json.writeValue(risposta.getOutputStream(), Map.of("error", codice, "error_description", descrizione));
    }

    /** Quello che serve del token di accesso, letto senza fidarsi di claim mancanti o malformati. */
    private record TokenLetto(UUID account, RuoloUtente ruolo, long versione, String collegamento, String clientId,
            Set<Ambito> ambiti) {

        static Optional<TokenLetto> da(JwtAuthenticationToken token) {
            Jwt jwt = token.getToken();
            Object versione = jwt.getClaim(TokenAssistenti.CLAIM_VERSIONE);
            String collegamento = jwt.getClaimAsString(TokenAssistenti.CLAIM_COLLEGAMENTO);
            String soggetto = jwt.getSubject();
            String ruolo = jwt.getClaimAsString(TokenAssistenti.CLAIM_RUOLO);
            if (!(versione instanceof Number numero) || collegamento == null || soggetto == null || ruolo == null) {
                return Optional.empty();
            }
            try {
                Set<Ambito> ambiti = EnumSet.noneOf(Ambito.class);
                token.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                        .filter(nome -> nome != null && nome.startsWith(PREFISSO_AMBITO))
                        .map(nome -> Ambito.da(nome.substring(PREFISSO_AMBITO.length())))
                        .flatMap(Optional::stream).forEach(ambiti::add);
                return Optional.of(new TokenLetto(UUID.fromString(soggetto), RuoloUtente.valueOf(ruolo),
                        numero.longValue(), collegamento, jwt.getClaimAsString(TokenAssistenti.CLAIM_CLIENT), ambiti));
            } catch (IllegalArgumentException e) {
                return Optional.empty();
            }
        }
    }

    /** Ripropone il corpo già letto al server MCP. */
    private static final class CorpoGiaLetto extends HttpServletRequestWrapper {

        private final byte[] corpo;

        CorpoGiaLetto(HttpServletRequest richiesta, byte[] corpo) {
            super(richiesta);
            this.corpo = corpo;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream origine = new ByteArrayInputStream(corpo);
            return new ServletInputStream() {
                @Override
                public int read() {
                    return origine.read();
                }

                @Override
                public int read(byte[] destinazione, int inizio, int lunghezza) {
                    return origine.read(destinazione, inizio, lunghezza);
                }

                @Override
                public boolean isFinished() {
                    return origine.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener ascoltatore) {
                    throw new UnsupportedOperationException();
                }
            };
        }

        @Override
        public int getContentLength() {
            return corpo.length;
        }

        @Override
        public long getContentLengthLong() {
            return corpo.length;
        }
    }
}
