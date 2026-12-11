package it.unina.picus.shared;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.List;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * Limite in byte del corpo di ogni richiesta che non sia un modulo HTML o un caricamento multipart, applicato mentre
 * si legge e prima della deserializzazione JSON: un corpo oltre il limite riceve {@code 413} con il corpo comune
 * degli errori e non arriva mai a Jackson. Senza limite un corpo enorme, anche anonimo, occuperebbe memoria e CPU
 * dell'unica istanza.
 *
 * <p>Vale il primo limite dichiarato dai moduli ({@link LimiteCorpo}) che corrisponde alla richiesta; poi
 * {@value #LIMITE_ANONIMO} byte per accesso e link ({@code /login}, {@code /api/auth/**}) e {@value #LIMITE_COMUNE}
 * byte per tutte le altre. I moduli HTML li limita Tomcat; i caricamenti, {@code spring.servlet.multipart}.</p>
 */
class LimiteCorpoRichiesteFilter extends OncePerRequestFilter {

    static final int LIMITE_ANONIMO = 16 * 1024;
    static final int LIMITE_COMUNE = 256 * 1024;
    static final String MESSAGGIO = "La richiesta è troppo grande.";

    private static final Set<String> SENZA_CORPO = Set.of("GET", "HEAD", "OPTIONS", "TRACE");
    private static final PathPatternRequestMatcher.Builder PERCORSO = PathPatternRequestMatcher.withDefaults();
    private static final RequestMatcher ANONIME = new OrRequestMatcher(
            PERCORSO.matcher("/login"), PERCORSO.matcher("/api/auth/**"));

    private final List<LimiteCorpo> limitiDeiModuli;
    private final JsonMapper json;

    LimiteCorpoRichiesteFilter(List<LimiteCorpo> limitiDeiModuli, JsonMapper json) {
        this.limitiDeiModuli = List.copyOf(limitiDeiModuli);
        this.json = json;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return SENZA_CORPO.contains(request.getMethod()) || moduloOCaricamento(request.getContentType());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        int limite = limite(request);
        if (request.getContentLengthLong() > limite) {
            rifiuta(response);
            return;
        }
        byte[] corpo = request.getInputStream().readNBytes(limite + 1);
        if (corpo.length > limite) {
            rifiuta(response);
            return;
        }
        chain.doFilter(new RichiestaInMemoria(request, corpo), response);
    }

    private int limite(HttpServletRequest request) {
        return limitiDeiModuli.stream()
                .filter(limite -> limite.richieste().matches(request))
                .findFirst()
                .map(LimiteCorpo::massimoByte)
                .orElse(ANONIME.matches(request) ? LIMITE_ANONIMO : LIMITE_COMUNE);
    }

    /**
     * I parametri di un modulo HTML li legge Tomcat dalla richiesta originale: il corpo non va consumato qui. Lo
     * stesso per i caricamenti multipart.
     */
    private static boolean moduloOCaricamento(String contentType) {
        if (contentType == null) {
            return false;
        }
        try {
            MediaType tipo = MediaType.parseMediaType(contentType);
            return MediaType.APPLICATION_FORM_URLENCODED.includes(tipo) || MediaType.MULTIPART_FORM_DATA.includes(tipo);
        } catch (InvalidMediaTypeException e) {
            return false;
        }
    }

    private void rifiuta(HttpServletResponse response) throws IOException {
        response.setStatus(HttpStatus.PAYLOAD_TOO_LARGE.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        json.writeValue(response.getOutputStream(),
                ErroreApi.risposta(HttpStatus.PAYLOAD_TOO_LARGE, MESSAGGIO).getBody());
    }

    /** Ripropone il corpo già letto, così il resto della catena lo legge normalmente. */
    private static final class RichiestaInMemoria extends HttpServletRequestWrapper {

        private final byte[] corpo;

        RichiestaInMemoria(HttpServletRequest request, byte[] corpo) {
            super(request);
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
                public boolean isFinished() {
                    return origine.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener listener) {
                    throw new UnsupportedOperationException();
                }
            };
        }

        @Override
        public BufferedReader getReader() throws IOException {
            String codifica = getCharacterEncoding() == null ? "UTF-8" : getCharacterEncoding();
            return new BufferedReader(new InputStreamReader(getInputStream(), codifica));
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
