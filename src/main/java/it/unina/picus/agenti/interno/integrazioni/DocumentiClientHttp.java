package it.unina.picus.agenti.interno.integrazioni;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;

import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.DocumentiClient;
import it.unina.picus.agenti.interno.dominio.DocumentoClient;
import it.unina.picus.agenti.interno.dominio.DocumentoClientNonLeggibileException;
import it.unina.picus.agenti.interno.dominio.DocumentoClientNonValidoException;
import it.unina.picus.agenti.interno.dominio.DominiAmmessi;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Legge i documenti dei client in HTTPS, con le cautele contro le richieste verso la rete interna: solo domini ammessi
 * dal Banco (controllati di nuovo qui), indirizzi risolti una volta sola e tutti pubblici (limiti in ADR-022),
 * connessione proprio all'indirizzo verificato, così un DNS che cambia risposta tra controllo e connessione non porta
 * altrove, certificato verificato sul nome del dominio, nessun reindirizzamento, tempo massimo breve, che comprende la
 * risoluzione del nome, e documento piccolo.
 */
@Component
class DocumentiClientHttp implements DocumentiClient {

    private static final TypeReference<Map<String, Object>> OGGETTO = new TypeReference<>() {
    };
    private static final int INTESTAZIONI_MASSIME = 16 * 1024;
    private static final String TROPPO_LENTO = "documento troppo lento";

    /** Risoluzioni dei nomi insieme: una bloccata tiene il suo thread finché il sistema non rinuncia. */
    private static final int RISOLUZIONI_MASSIME = 16;

    private final Duration attesa;
    private final int dimensioneMassima;
    private final Function<String, InetAddress> risoluzione;
    private final ExecutorService risoluzioni = new ThreadPoolExecutor(0, RISOLUZIONI_MASSIME, 30, TimeUnit.SECONDS,
            new SynchronousQueue<>(), Thread.ofPlatform().daemon().name("agenti-dns-", 0).factory());
    private final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    DocumentiClientHttp(@Value("${picus.agenti.client.attesa:PT3S}") Duration attesa,
            @Value("${picus.agenti.client.dimensione-massima:5120}") int dimensioneMassima) {
        this(attesa, dimensioneMassima, DocumentiClientHttp::indirizzoPubblico);
    }

    /** Con un'altra risoluzione dei nomi, per le prove. */
    DocumentiClientHttp(Duration attesa, int dimensioneMassima, Function<String, InetAddress> risoluzione) {
        this.attesa = attesa;
        this.dimensioneMassima = dimensioneMassima;
        this.risoluzione = risoluzione;
    }

    @Override
    public DocumentoClient leggi(URI clientId, DominiAmmessi ammessi) {
        if (!ammessi.contains(clientId)) {
            throw new DocumentoClientNonValidoException("dominio non ammesso");
        }
        long scadenza = System.nanoTime() + attesa.toNanos();
        InetAddress verificato = risolvi(clientId.getHost(), scadenza);
        byte[] corpo = scarica(clientId, verificato, scadenza);
        try {
            return DocumentoClient.leggi(clientId, json.readValue(corpo, OGGETTO));
        } catch (JacksonException e) {
            throw new DocumentoClientNonValidoException("JSON non leggibile");
        }
    }

    /** Risolve e verifica l'host entro la scadenza: la risoluzione di sistema non ha un tempo massimo proprio. */
    private InetAddress risolvi(String host, long scadenza) {
        Future<InetAddress> risolto;
        try {
            risolto = risoluzioni.submit(() -> risoluzione.apply(host));
        } catch (RejectedExecutionException e) {
            throw new DocumentoClientNonLeggibileException("troppe risoluzioni di nomi in corso");
        }
        try {
            return risolto.get(restante(scadenza), TimeUnit.MILLISECONDS);
        } catch (TimeoutException | SocketTimeoutException e) {
            risolto.cancel(true);
            throw new DocumentoClientNonLeggibileException(TROPPO_LENTO);
        } catch (InterruptedException e) {
            risolto.cancel(true);
            Thread.currentThread().interrupt();
            throw new DocumentoClientNonLeggibileException("lettura interrotta");
        } catch (ExecutionException e) {
            if (e.getCause() instanceof DocumentoClientNonValidoException motivo) {
                throw motivo;
            }
            throw new IllegalStateException("Risoluzione del nome non riuscita", e.getCause());
        }
    }

    /**
     * Scarica il documento dall'indirizzo del suo host, risolto qui senza controlli: per le prove su un server locale.
     *
     * @param indirizzo indirizzo del documento
     * @return corpo JSON entro il limite di byte configurato
     */
    byte[] scarica(URI indirizzo) {
        try {
            return scarica(indirizzo, InetAddress.getByName(indirizzo.getHost()),
                    System.nanoTime() + attesa.toNanos());
        } catch (UnknownHostException e) {
            throw new DocumentoClientNonLeggibileException("host sconosciuto");
        }
    }

    /**
     * Scarica il documento collegandosi all'indirizzo già verificato. La stessa scadenza copre connessione,
     * intestazioni e corpo, anche se il server continua a inviare piccoli frammenti. La richiesta è HTTP/1.0 con
     * {@code Connection: close}: il corpo arriva intero fino alla lunghezza dichiarata o alla chiusura.
     *
     * @param indirizzo indirizzo del documento: nome per l'intestazione Host e il certificato, porta e percorso
     * @param verso indirizzo IP a cui collegarsi
     * @param scadenza istante di {@link System#nanoTime()} entro cui finire
     * @return corpo JSON entro il limite di byte configurato
     */
    private byte[] scarica(URI indirizzo, InetAddress verso, long scadenza) {
        boolean https = "https".equalsIgnoreCase(indirizzo.getScheme());
        int porta = indirizzo.getPort() != -1 ? indirizzo.getPort() : (https ? 443 : 80);
        try (Socket diretta = new Socket()) {
            diretta.connect(new InetSocketAddress(verso, porta), restante(scadenza));
            diretta.setSoTimeout(restante(scadenza));
            if (!https) {
                return scambia(diretta, indirizzo, scadenza);
            }
            SSLSocketFactory fabbrica = (SSLSocketFactory) SSLSocketFactory.getDefault();
            try (SSLSocket tls = (SSLSocket) fabbrica.createSocket(diretta, indirizzo.getHost(), porta, true)) {
                verificaNome(tls, indirizzo.getHost());
                return scambia(tls, indirizzo, scadenza);
            }
        } catch (SocketTimeoutException e) {
            throw new DocumentoClientNonLeggibileException(TROPPO_LENTO);
        } catch (IOException e) {
            throw new DocumentoClientNonLeggibileException("lettura non riuscita (limite " + dimensioneMassima
                    + " byte)");
        }
    }

    private static String richiesta(URI indirizzo) {
        String percorso = indirizzo.getRawPath() == null || indirizzo.getRawPath().isEmpty() ? "/"
                : indirizzo.getRawPath();
        if (indirizzo.getRawQuery() != null) {
            percorso += "?" + indirizzo.getRawQuery();
        }
        String host = indirizzo.getHost() + (indirizzo.getPort() == -1 ? "" : ":" + indirizzo.getPort());
        return "GET " + percorso + " HTTP/1.0\r\nHost: " + host
                + "\r\nAccept: application/json\r\nConnection: close\r\n\r\n";
    }

    /** Invia la richiesta e legge la risposta sulla connessione, in chiaro o TLS. */
    private byte[] scambia(Socket socket, URI indirizzo, long scadenza) throws IOException {
        OutputStream uscita = socket.getOutputStream();
        uscita.write(richiesta(indirizzo).getBytes(StandardCharsets.US_ASCII));
        uscita.flush();
        return leggiRisposta(socket, scadenza);
    }

    /** SNI e verifica del certificato sul nome del dominio, poi l'handshake sulla connessione già aperta. */
    private static void verificaNome(SSLSocket tls, String host) throws IOException {
        SSLParameters parametri = tls.getSSLParameters();
        parametri.setEndpointIdentificationAlgorithm("HTTPS");
        parametri.setServerNames(List.of(new SNIHostName(host)));
        tls.setSSLParameters(parametri);
        tls.startHandshake();
    }

    private byte[] leggiRisposta(Socket socket, long scadenza) throws IOException {
        InputStream entrata = socket.getInputStream();
        String[] righe = intestazioni(socket, entrata, scadenza).split("\r\n");
        String[] stato = righe[0].split(" ");
        if (stato.length < 2 || !stato[0].startsWith("HTTP/")) {
            throw new DocumentoClientNonValidoException("risposta non valida");
        }
        if (!"200".equals(stato[1])) {
            String motivo = "risposta " + stato[1];
            throw provvisorio(stato[1]) ? new DocumentoClientNonLeggibileException(motivo)
                    : new DocumentoClientNonValidoException(motivo);
        }
        String tipo = "";
        long lunghezza = -1;
        for (int i = 1; i < righe.length; i++) {
            int separatore = righe[i].indexOf(':');
            if (separatore <= 0) {
                continue;
            }
            String nome = righe[i].substring(0, separatore).strip().toLowerCase(Locale.ROOT);
            String valore = righe[i].substring(separatore + 1).strip();
            if (nome.equals("content-type")) {
                tipo = valore.toLowerCase(Locale.ROOT);
            } else if (nome.equals("content-length")) {
                try {
                    lunghezza = Long.parseLong(valore);
                } catch (NumberFormatException e) {
                    throw new DocumentoClientNonValidoException("risposta non valida");
                }
            } else if (nome.equals("transfer-encoding")) {
                throw new DocumentoClientNonValidoException("risposta non valida");
            }
        }
        if (!tipo.contains("json")) {
            throw new DocumentoClientNonValidoException("il documento non è JSON");
        }
        if (lunghezza > dimensioneMassima) {
            throw new DocumentoClientNonValidoException("lettura non riuscita (limite " + dimensioneMassima
                    + " byte)");
        }
        return corpo(socket, entrata, scadenza, lunghezza);
    }

    /** Stati che parlano del sito e non del documento: attesa scaduta, troppe richieste, errore del server. */
    private static boolean provvisorio(String stato) {
        return stato.equals("408") || stato.equals("429") || stato.startsWith("5");
    }

    private static String intestazioni(Socket socket, InputStream entrata, long scadenza) throws IOException {
        ByteArrayOutputStream letti = new ByteArrayOutputStream();
        int ultimi = 0;
        while (ultimi != 0x0d0a0d0a) {
            int letto = leggiByte(socket, entrata, scadenza);
            if (letto < 0) {
                throw new DocumentoClientNonLeggibileException("risposta incompleta");
            }
            letti.write(letto);
            if (letti.size() > INTESTAZIONI_MASSIME) {
                throw new DocumentoClientNonValidoException("intestazioni troppo lunghe");
            }
            ultimi = (ultimi << 8) | letto;
        }
        byte[] tutto = letti.toByteArray();
        return new String(tutto, 0, tutto.length - 4, StandardCharsets.ISO_8859_1);
    }

    private byte[] corpo(Socket socket, InputStream entrata, long scadenza, long lunghezza) throws IOException {
        ByteArrayOutputStream corpo = new ByteArrayOutputStream();
        byte[] blocco = new byte[1024];
        while (lunghezza < 0 || corpo.size() < lunghezza) {
            socket.setSoTimeout(restante(scadenza));
            int letti = entrata.read(blocco);
            if (letti < 0) {
                if (lunghezza >= 0) {
                    throw new DocumentoClientNonLeggibileException("risposta incompleta");
                }
                break;
            }
            corpo.write(blocco, 0, letti);
            if (corpo.size() > dimensioneMassima) {
                throw new DocumentoClientNonValidoException("lettura non riuscita (limite " + dimensioneMassima
                        + " byte)");
            }
        }
        return corpo.toByteArray();
    }

    private static int leggiByte(Socket socket, InputStream entrata, long scadenza) throws IOException {
        socket.setSoTimeout(restante(scadenza));
        return entrata.read();
    }

    /** {@return millisecondi alla scadenza, almeno uno} */
    private static int restante(long scadenza) throws SocketTimeoutException {
        long nanosecondi = scadenza - System.nanoTime();
        if (nanosecondi <= 0) {
            throw new SocketTimeoutException(TROPPO_LENTO);
        }
        return (int) Math.max(1, Math.min(Integer.MAX_VALUE, nanosecondi / 1_000_000));
    }

    /**
     * Risolve l'host una volta sola e sceglie il primo indirizzo, dopo aver verificato che siano tutti pubblici.
     *
     * @param host host del documento
     * @return indirizzo a cui collegarsi
     */
    static InetAddress indirizzoPubblico(String host) {
        InetAddress[] indirizzi;
        try {
            indirizzi = InetAddress.getAllByName(host);
        } catch (UnknownHostException e) {
            throw new DocumentoClientNonLeggibileException("host sconosciuto");
        }
        for (InetAddress indirizzo : indirizzi) {
            if (!pubblico(indirizzo)) {
                throw new DocumentoClientNonValidoException("host con un indirizzo non pubblico");
            }
        }
        return indirizzi[0];
    }

    static boolean pubblico(InetAddress indirizzo) {
        if (indirizzo.isAnyLocalAddress() || indirizzo.isLoopbackAddress() || indirizzo.isLinkLocalAddress()
                || indirizzo.isSiteLocalAddress() || indirizzo.isMulticastAddress()) {
            return false;
        }
        byte[] b = indirizzo.getAddress();
        if (indirizzo instanceof Inet4Address) {
            int primo = b[0] & 0xff;
            int secondo = b[1] & 0xff;
            // 0/8, 100.64/10 (CGNAT), 192.0.0/24, 198.18/15 (prove), 240/4 (riservati)
            return primo != 0 && !(primo == 100 && secondo >= 64 && secondo <= 127)
                    && !(primo == 192 && secondo == 0 && (b[2] & 0xff) == 0)
                    && !(primo == 198 && (secondo == 18 || secondo == 19)) && primo < 240;
        }
        if (indirizzo instanceof Inet6Address) {
            int primo = b[0] & 0xff;
            // Solo unicast globale 2000::/3. Esclude anche NAT64 e indirizzi compatibili IPv4.
            return (primo & 0xe0) == 0x20;
        }
        return false;
    }
}
