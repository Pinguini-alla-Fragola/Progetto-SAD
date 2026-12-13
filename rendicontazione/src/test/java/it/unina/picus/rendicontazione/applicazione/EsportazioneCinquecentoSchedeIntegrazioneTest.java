package it.unina.picus.rendicontazione.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import it.unina.picus.rendicontazione.comune.CompilatoriDiProva;
import it.unina.picus.rendicontazione.comune.IdentitaAutenticata;
import it.unina.picus.rendicontazione.comune.IntegrazioneServizio;
import it.unina.picus.rendicontazione.comune.Ruolo;
import it.unina.picus.rendicontazione.dominio.FigureDiProva;
import it.unina.picus.rendicontazione.dominio.Trimestre;

/**
 * Lo zip di un trimestre con 500 schede esce in streaming: una scheda alla volta, senza tenere in memoria l'archivio
 * intero. Il flusso della risposta riceve scritture piccole fin dalle prime schede, mentre chi scarica legge le voci.
 *
 * <p>Per la prova con poca memoria: {@code mvn test -Dtest=EsportazioneCinquecentoSchedeIntegrazioneTest
 * -DargLine=-Xmx128m}.</p>
 */
@IntegrazioneServizio
@Import(CalendarioMonitoraggioDiProva.Configurazione.class)
@DisplayName("Zip di 500 schede in streaming")
class EsportazioneCinquecentoSchedeIntegrazioneTest {

    private static final int SCHEDE = 500;

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private LimiteEsportazioni limite;
    @Autowired
    private CalendarioMonitoraggioDiProva calendario;

    private CompilatoriDiProva dati;

    @BeforeEach
    void prepara() {
        calendario.dopo(2026, 2);
        dati = new CompilatoriDiProva(jdbc);
        dati.svuota();
        List<Object[]> righe = new ArrayList<>();
        List<Object[]> compilatori = new ArrayList<>();
        Timestamp adesso = Timestamp.from(Instant.now());
        for (int i = 0; i < SCHEDE; i++) {
            UUID autore = UUID.randomUUID();
            compilatori.add(new Object[] {autore, "Operatore " + i, adesso});
            righe.add(new Object[] {UUID.randomUUID(), autore, adesso, "Nome" + i, "Cognome" + i});
        }
        jdbc.batchUpdate("""
                insert into compilatori (account_id, ruolo, stato, nome, riferimento, sequenza, aggiornato_il)
                values (?, 'OPERATORE', 'ATTIVO', ?, 'INTERNO_BANCO', 1, ?)
                """, compilatori);
        jdbc.batchUpdate("""
                insert into schede (id, autore_id, tipo, anno, trimestre, inviata_il, nome, cognome, codice_fiscale,
                    luogo_nascita, data_nascita, tipologia_contratto, livello, costo_orario, ore,
                    nuclei_incontrati, nuclei_servizi_pubblici, nuclei_servizi_privati, donne, uomini, eta_minori,
                    eta_18_29, eta_30_64, eta_da_65, disabilita, paesi_terzi, stranieri_minoranze, senza_dimora)
                values (?, ?, 'OPERATORE', 2026, 2, ?, ?, ?, 'SPSMRC85M01F839K', 'Napoli', date '1985-08-01',
                    'PART_TIME_INDETERMINATO', 'D1', 18.40, 126.50,
                    24, 9, 3, 31, 27, 12, 9, 29, 8, 4, 6, 9, 2)
                """, righe);
        jdbc.batchUpdate("insert into schede_figure (scheda_id, figura_id, ore) values (?, ?, 126.50)",
                righe.stream().map(riga -> new Object[] {riga[0], FigureDiProva.ASSISTENTE_SOCIALE}).toList());
    }

    @AfterEach
    void ripristina() {
        calendario.ripristina();
        dati.svuota();
    }

    @Test
    @DisplayName("500 schede: 500 voci lette mentre l'archivio si scrive, nessuna scrittura grande")
    void cinquecentoSchedeInStreaming() throws Exception {
        IdentitaAutenticata banco = new IdentitaAutenticata(UUID.randomUUID(), Ruolo.BANCO);
        PipedInputStream lettura = new PipedInputStream(64 * 1024);
        Misura misura = new Misura(new PipedOutputStream(lettura));

        try (ExecutorService esecutore = Executors.newSingleThreadExecutor()) {
            Future<List<String>> voci = esecutore.submit(() -> voci(lettura));
            limite.zip(banco, new Trimestre(2026, 2), (nome, tipo) -> misura);
            misura.close();

            List<String> lette = voci.get(60, TimeUnit.SECONDS);
            assertThat(lette).hasSize(SCHEDE).allMatch(nome -> nome.startsWith("operatori/"));
        }
        assertThat(misura.totale).as("byte dell'archivio").isGreaterThan(SCHEDE * 1000L);
        assertThat(misura.massima).as("la scrittura più grande è al più una scheda, non l'archivio")
                .isLessThan(misura.totale / 100);
        assertThat(misura.scritture).isGreaterThan(SCHEDE);
    }

    private static List<String> voci(InputStream lettura) throws IOException {
        List<String> nomi = new ArrayList<>();
        try (ZipInputStream zip = new ZipInputStream(lettura)) {
            for (ZipEntry voce = zip.getNextEntry(); voce != null; voce = zip.getNextEntry()) {
                nomi.add(voce.getName());
                zip.transferTo(OutputStream.nullOutputStream());
            }
            // Le voci finiscono all'inizio dell'indice centrale, che l'archivio sta ancora scrivendo: chi scarica legge
            // fino in fondo, altrimenti la chiusura del tubo interrompe la scrittura.
            lettura.transferTo(OutputStream.nullOutputStream());
        }
        return nomi;
    }

    /** Conta byte e dimensione delle scritture che arrivano al flusso della risposta. */
    private static final class Misura extends OutputStream {

        private final OutputStream uscita;
        private long totale;
        private long massima;
        private long scritture;

        private Misura(OutputStream uscita) {
            this.uscita = uscita;
        }

        @Override
        public void write(int dato) throws IOException {
            write(new byte[] {(byte) dato}, 0, 1);
        }

        @Override
        public void write(byte[] dati, int inizio, int lunghezza) throws IOException {
            totale += lunghezza;
            massima = Math.max(massima, lunghezza);
            scritture++;
            uscita.write(dati, inizio, lunghezza);
        }

        @Override
        public void flush() throws IOException {
            uscita.flush();
        }

        @Override
        public void close() throws IOException {
            uscita.close();
        }
    }
}
