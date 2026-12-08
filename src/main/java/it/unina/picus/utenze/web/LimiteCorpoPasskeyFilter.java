package it.unina.picus.utenze.web;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;

import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import it.unina.picus.shared.ErroreApi;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * Limite in byte del corpo delle richieste passkey, applicato mentre si legge e prima della deserializzazione
 * JSON. Oltre {@value #LIMITE_BYTE} byte risponde {@code 413} con il corpo comune degli errori. Il corpo di una
 * richiesta valida (la risposta del dispositivo, al massimo 16 KB di testo, più l'involucro JSON) sta largo nel
 * limite.
 */
class LimiteCorpoPasskeyFilter extends OncePerRequestFilter {

    static final int LIMITE_BYTE = 32 * 1024;
    static final String MESSAGGIO = "La richiesta è troppo grande.";

    private static final PathPatternRequestMatcher.Builder PERCORSO = PathPatternRequestMatcher.withDefaults();
    private static final RequestMatcher LIMITATE = new OrRequestMatcher(
            PERCORSO.matcher(HttpMethod.POST, "/api/auth/passkey/**"),
            PERCORSO.matcher(HttpMethod.POST, "/api/utenze/passkey/**"),
            PERCORSO.matcher(HttpMethod.PUT, "/api/utenze/passkey/**"),
            PERCORSO.matcher(HttpMethod.POST, "/api/impostazioni/sblocco/passkey/**"));

    private final JsonMapper json;

    LimiteCorpoPasskeyFilter(JsonMapper json) {
        this.json = json;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !LIMITATE.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (request.getContentLengthLong() > LIMITE_BYTE) {
            rifiuta(response);
            return;
        }
        byte[] corpo = request.getInputStream().readNBytes(LIMITE_BYTE + 1);
        if (corpo.length > LIMITE_BYTE) {
            rifiuta(response);
            return;
        }
        chain.doFilter(new RichiestaInMemoria(request, corpo), response);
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
