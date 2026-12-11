package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.apache.tomcat.util.http.fileupload.impl.FileCountLimitExceededException;
import org.apache.tomcat.util.http.fileupload.impl.FileSizeLimitExceededException;
import org.apache.tomcat.util.http.fileupload.impl.FileUploadIOException;
import org.apache.tomcat.util.http.fileupload.impl.SizeLimitExceededException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;

import it.unina.picus.comunicazioni.interno.dominio.CampoComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.RegolaAllegati;

/** Messaggi dei limiti che Tomcat applica al modulo prima delle regole (#490): ognuno dice la causa vera. */
@Tag("issue-490")
@Tag("unit")
@DisplayName("Limiti del modulo multipart delle comunicazioni")
class ErroriModuloMultipartTest {

    /** Limite di peso dell'intera richiesta multipart, più largo di quello del singolo file. */
    private static final long LIMITE_RICHIESTA = 26L * 1024 * 1024;

    private final ErroriComunicazioni errori = new ErroriComunicazioni();

    @Test
    @DisplayName("L'intestazione della parte oltre il limite riguarda il nome del file, non il peso")
    void intestazioneTroppoLunga() {
        var intestazione = new FileUploadIOException(new SizeLimitExceededException(
                "Header section has more than 4096 bytes (maybe it is not properly terminated)", -1, 4096));

        assertThat(messaggio(new MultipartException("Failed to parse multipart servlet request",
                new IllegalStateException(intestazione)))).isEqualTo("Il nome di un allegato è troppo lungo");
    }

    @Test
    @DisplayName("Un file o una richiesta oltre il limite di peso restano un allegato troppo pesante")
    void pesoTroppoAlto() {
        var file = new FileSizeLimitExceededException("file", 6_000_000, RegolaAllegati.DIMENSIONE_MASSIMA_BYTE);
        var richiesta = new SizeLimitExceededException("request", 30_000_000, LIMITE_RICHIESTA);

        assertThat(messaggio(new MaxUploadSizeExceededException(RegolaAllegati.DIMENSIONE_MASSIMA_BYTE,
                new IllegalStateException(file)))).isEqualTo(RegolaAllegati.MESSAGGIO_ALLEGATO_TROPPO_GRANDE);
        assertThat(messaggio(new MaxUploadSizeExceededException(LIMITE_RICHIESTA,
                new IllegalStateException(new FileUploadIOException(richiesta)))))
                .isEqualTo(RegolaAllegati.MESSAGGIO_ALLEGATO_TROPPO_GRANDE);
    }

    @Test
    @DisplayName("Troppe parti restano troppi allegati")
    void troppeParti() {
        assertThat(messaggio(new MultipartException("parti", new IllegalStateException(
                new FileCountLimitExceededException("attachment", 10)))))
                .isEqualTo(RegolaAllegati.MESSAGGIO_TROPPI_ALLEGATI);
    }

    private String messaggio(MultipartException causa) {
        var risposta = errori.moduloTroppoGrande(causa);
        assertThat(risposta.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        return risposta.getBody().campi().get(CampoComunicazione.ALLEGATI);
    }
}
