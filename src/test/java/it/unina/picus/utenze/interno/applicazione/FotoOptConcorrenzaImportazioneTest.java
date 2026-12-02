package it.unina.picus.utenze.interno.applicazione;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.utenze.api.SediOptApi;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;

/** La foto salvata durante un cambio di comune del CSV non deve riportare il profilo alla sede precedente. */
@IntegrazionePostgresql
class FotoOptConcorrenzaImportazioneTest {

    @Autowired SediOptApi sedi;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transazioni;

    private DatiSintetici dati;
    private UUID opt;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        opt = dati.opt("OPT di prova", "napoli");
        jdbc.update("update utenze_profili_opt set sede_indirizzo = 'Via Toledo 10', sede_latitudine = 40.8413, "
                + "sede_longitudine = 14.2488 where account_id = ?", opt);
    }

    @AfterEach
    void ripristina() {
        dati.svuota();
    }

    @Test
    void laFotoCaricataDuranteIlCambioDiComuneNonRipristinaLaSedePrecedente() throws Exception {
        byte[] immagine = png();

        CompletableFuture<?> caricamento = duranteIlCambioDiComune(identita -> sedi.aggiornaFoto(identita, immagine));

        caricamento.get(10, SECONDS);
        assertComuneCambiatoESedeVuota();
        assertThat(jdbc.queryForObject("select foto_versione from utenze_profili_opt where account_id = ?",
                Long.class, opt)).isNotNull();
        assertThat(jdbc.queryForObject("select count(*) from utenze_foto_opt where account_id = ?",
                Integer.class, opt)).isOne();
    }

    @Test
    void laFotoRimossaDuranteIlCambioDiComuneNonRipristinaLaSedePrecedente() throws Exception {
        jdbc.update("update utenze_profili_opt set foto_versione = 7 where account_id = ?", opt);

        CompletableFuture<?> rimozione = duranteIlCambioDiComune(sedi::rimuoviFoto);

        rimozione.get(10, SECONDS);
        assertComuneCambiatoESedeVuota();
        assertThat(jdbc.queryForObject("select foto_versione from utenze_profili_opt where account_id = ?",
                Long.class, opt)).isNull();
    }

    /**
     * Riproduce l'importazione: blocca l'account, sposta l'OPT a Pozzuoli e cancella la sede. Il comando sulla
     * foto parte mentre la transazione è aperta e la conferma arriva solo quando il comando è in attesa.
     */
    private CompletableFuture<?> duranteIlCambioDiComune(Function<IdentitaAutenticata, ?> comando) {
        IdentitaAutenticata identita = new IdentitaAutenticata(opt, RuoloUtente.OPT);
        return new TransactionTemplate(transazioni).execute(stato -> {
            jdbc.queryForObject("select id from utenze_account where id = ? for update", UUID.class, opt);
            jdbc.update("update utenze_profili_opt set comune_codice = 'pozzuoli', sede_indirizzo = null, "
                    + "sede_latitudine = null, sede_longitudine = null where account_id = ?", opt);
            CompletableFuture<?> esecuzione = CompletableFuture.supplyAsync(() -> comando.apply(identita));
            attendiCheIlComandoSiaInAttesa(esecuzione);
            return esecuzione;
        });
    }

    private void attendiCheIlComandoSiaInAttesa(CompletableFuture<?> esecuzione) {
        long limite = System.nanoTime() + SECONDS.toNanos(10);
        while (System.nanoTime() < limite && !esecuzione.isDone()) {
            Integer inAttesa = jdbc.queryForObject("""
                    select count(*) from pg_stat_activity
                    where datname = current_database() and wait_event_type = 'Lock'
                    """, Integer.class);
            if (inAttesa != null && inAttesa > 0) {
                return;
            }
            Thread.onSpinWait();
        }
        throw new AssertionError("Il comando sulla foto non ha atteso il lock dell'importazione");
    }

    private void assertComuneCambiatoESedeVuota() {
        Map<String, Object> profilo = jdbc.queryForMap("select comune_codice, sede_indirizzo, sede_latitudine, "
                + "sede_longitudine from utenze_profili_opt where account_id = ?", opt);
        assertThat(profilo.get("comune_codice")).isEqualTo("pozzuoli");
        assertThat(profilo.get("sede_indirizzo")).isNull();
        assertThat(profilo.get("sede_latitudine")).isNull();
        assertThat(profilo.get("sede_longitudine")).isNull();
    }

    private static byte[] png() throws IOException {
        var immagine = new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB);
        var uscita = new ByteArrayOutputStream();
        ImageIO.write(immagine, "png", uscita);
        return uscita.toByteArray();
    }
}
