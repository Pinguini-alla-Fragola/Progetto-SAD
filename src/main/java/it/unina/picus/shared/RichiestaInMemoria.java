package it.unina.picus.shared;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

/**
 * Richiesta con il corpo già letto in memoria: il resto della catena lo legge normalmente, anche più di una volta. Il
 * limite di dimensione lo applica chi legge il corpo.
 */
public final class RichiestaInMemoria extends HttpServletRequestWrapper {

    private final byte[] corpo;

    /**
     * @param richiesta richiesta originale, con il corpo già consumato
     * @param corpo corpo letto
     */
    public RichiestaInMemoria(HttpServletRequest richiesta, byte[] corpo) {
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
