package it.unina.picus.comunicazioni.web;

import static it.unina.picus.comunicazioni.web.ComunicazioniHttp.PAGINE_ALLEGATO;
import static it.unina.picus.comunicazioni.web.ComunicazioniHttp.campi;
import static it.unina.picus.comunicazioni.web.ComunicazioniHttp.inviata;
import static it.unina.picus.shared.ClientHttp.assertDiniegoSenzaCorpo;
import static it.unina.picus.shared.ClientHttp.assertErrorePubblico;
import static it.unina.picus.shared.ClientHttp.assertNonAutenticatoSenzaDati;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import javax.imageio.ImageIO;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoDestinatari;
import it.unina.picus.comunicazioni.web.ComunicazioniHttp.File;
import it.unina.picus.shared.ComunicazioniBlackBoxTest;
import it.unina.picus.shared.ScenarioAccessi.Account;

/**
 * Anteprima degli allegati PDF: il server disegna ogni pagina come immagine, così il browser mostra il documento
 * senza scaricarlo e senza interpretare il PDF. Chi può scaricare l'allegato ne vede le pagine, alle stesse
 * condizioni e con gli stessi esiti per chi non può.
 *
 * <p>Tecniche: <b>classi di equivalenza</b> sugli attori (destinatario, Banco mittente, OPT fuori dal gruppo, nessuna
 * sessione) e sugli allegati (PDF, immagine, inesistente); <b>valori limite</b> sul numero di pagina (0, 1, l'ultima,
 * l'ultima + 1) e sul formato (A4 verticale e orizzontale, che toccano limiti diversi della dimensione massima).</p>
 */
@DisplayName("Anteprima delle pagine dei PDF allegati")
class AnteprimaAllegatiTest extends ComunicazioniBlackBoxTest {

    private static final PDRectangle A4_ORIZZONTALE = new PDRectangle(PDRectangle.A4.getHeight(),
            PDRectangle.A4.getWidth());
    private static final String MESSAGGIO_NON_TROVATO = "Comunicazione o allegato non trovati";

    private ComunicazioniHttp comunicazioni;
    private Account banco;
    private Account destinatario;

    @BeforeEach
    void preparaClient() {
        comunicazioni = new ComunicazioniHttp(http);
        banco = scenario.banco();
        destinatario = scenario.optRichiedente();
    }

    @Test
    @DisplayName("Il destinatario vede quante pagine ha il PDF e ciascuna come immagine delle dimensioni annunciate")
    void destinatarioVedeLePagine() throws Exception {
        UUID allegato = allegati(inviaAlDestinatario(marcatore())).get("documento.pdf");

        MockHttpServletResponse elenco = comunicazioni.pagine(destinatario, allegato);

        assertThat(elenco.getStatus()).isEqualTo(200);
        assertThat(MediaType.parseMediaType(elenco.getContentType()).isCompatibleWith(MediaType.APPLICATION_JSON))
                .isTrue();
        assertThat(elenco.getHeader(HttpHeaders.CACHE_CONTROL)).contains("no-store");
        Map<String, Object> json = JsonPath.read(elenco.getContentAsString(), "$");
        assertThat(json).containsOnlyKeys("totale", "pagine");
        assertThat(json.get("totale")).isEqualTo(2);
        assertThat(JsonPath.<List<Map<String, Object>>>read(elenco.getContentAsString(), "$.pagine"))
                .as("A4 al doppio; A4 orizzontale ridotto alla larghezza massima di 1600 px")
                .containsExactly(Map.of("larghezza", 1190, "altezza", 1683),
                        Map.of("larghezza", 1600, "altezza", 1131));

        BufferedImage prima = immagine(comunicazioni.pagina(destinatario, allegato, 1), 1190, 1683);
        immagine(comunicazioni.pagina(destinatario, allegato, 2), 1600, 1131);
        assertThat(new Color(prima.getRGB(20, 20))).as("il quadrato rosso in alto a sinistra").isEqualTo(Color.RED);
        assertThat(new Color(prima.getRGB(600, 900))).as("il resto della pagina è bianco").isEqualTo(Color.WHITE);
    }

    @Test
    @DisplayName("Il Banco che l'ha inviata vede le pagine come il destinatario")
    void bancoVedeLePagine() throws Exception {
        UUID allegato = allegati(inviaAlDestinatario(marcatore())).get("documento.pdf");

        assertThat(comunicazioni.pagine(banco, allegato).getStatus()).isEqualTo(200);
        immagine(comunicazioni.pagina(banco, allegato, 2), 1600, 1131);
    }

    @Test
    @DisplayName("Valori limite: la pagina 0 e quella dopo l'ultima non esistono; un numero non numerico è un 400")
    void paginaFuoriDalDocumento() throws Exception {
        UUID allegato = allegati(inviaAlDestinatario(marcatore())).get("documento.pdf");

        for (int numero : new int[] {0, 3, 51}) {
            assertErrorePubblico(comunicazioni.pagina(destinatario, allegato, numero), 404, "NOT_FOUND",
                    MESSAGGIO_NON_TROVATO);
        }
        assertThat(comunicazioni.pagina(destinatario, allegato, "prima").getStatus()).isEqualTo(400);
    }

    @Test
    @DisplayName("Un'immagine allegata non ha pagine: si apre direttamente e qui risulta assente")
    void immagineSenzaPagine() throws Exception {
        UUID immagine = allegati(inviaAlDestinatario(marcatore())).get("foto.png");

        assertErrorePubblico(comunicazioni.pagine(destinatario, immagine), 404, "NOT_FOUND", MESSAGGIO_NON_TROVATO);
        assertErrorePubblico(comunicazioni.pagina(destinatario, immagine, 1), 404, "NOT_FOUND",
                MESSAGGIO_NON_TROVATO);
    }

    @Test
    @DisplayName("Allegato inesistente: lo stesso esito dello scaricamento, per il destinatario e per il Banco")
    void allegatoInesistente() throws Exception {
        UUID inesistente = UUID.randomUUID();

        for (Account attore : List.of(destinatario, banco)) {
            int scaricamento = comunicazioni.scarica(attore, inesistente).getStatus();
            assertThat(comunicazioni.pagine(attore, inesistente).getStatus()).isEqualTo(scaricamento);
            assertThat(comunicazioni.pagina(attore, inesistente, 1).getStatus()).isEqualTo(scaricamento);
        }
    }

    @Test
    @DisplayName("Una OPT fuori dal gruppo non vede né le pagine né la loro immagine: 403 senza corpo")
    void optFuoriDalGruppo() throws Exception {
        UUID allegato = allegati(inviaAlDestinatario(marcatore())).get("documento.pdf");
        Account estranea = scenario.optRichiedente();

        assertDiniegoSenzaCorpo(comunicazioni.pagine(estranea, allegato));
        assertDiniegoSenzaCorpo(comunicazioni.pagina(estranea, allegato, 1));
    }

    @Test
    @DisplayName("Senza sessione: 401 senza corpo e senza rimando al login")
    void senzaSessione() throws Exception {
        UUID allegato = allegati(inviaAlDestinatario(marcatore())).get("documento.pdf");

        assertNonAutenticatoSenzaDati(http.esegui(get(PAGINE_ALLEGATO, allegato).accept(MediaType.APPLICATION_JSON)));
        assertNonAutenticatoSenzaDati(http.esegui(get(PAGINE_ALLEGATO + "/1", allegato).accept(MediaType.ALL)));
    }

    // ------------------------------------------------------------------ verifiche

    private UUID inviaAlDestinatario(String marcatore) throws Exception {
        UUID scelto = comunicazioni.scegli(banco, TipoDestinatari.GRUPPO_OPT.name(), destinatario);
        List<File> file = List.of(new File("documento.pdf", MediaType.APPLICATION_PDF_VALUE, pdfDiDuePagine()),
                new File("foto.png", MediaType.IMAGE_PNG_VALUE, AllegatiComunicazioneTest.png(marcatore)));
        return inviata(comunicazioni.inviaMultipart(banco, campi("Anteprima " + marcatore,
                "Allegati da vedere " + marcatore, TipoDestinatari.GRUPPO_OPT.name(), List.of(scelto)), file)).id();
    }

    /** Identificativi degli allegati per nome, letti come li legge la pagina del destinatario. */
    private Map<String, UUID> allegati(UUID comunicazione) throws Exception {
        Map<String, Object> letta = comunicazioni.consultaOk(destinatario, comunicazione);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> dettagli = (List<Map<String, Object>>) letta.get("dettagliAllegati");
        return dettagli.stream().collect(Collectors.toMap(dettaglio -> (String) dettaglio.get("nomeFile"),
                dettaglio -> UUID.fromString((String) dettaglio.get("id"))));
    }

    /**
     * Immagine di una pagina: PNG delle dimensioni attese, mai in cache, con una politica che non lascia eseguire
     * nulla se il browser la aprisse come documento e con il tipo da non indovinare.
     */
    private static BufferedImage immagine(MockHttpServletResponse risposta, int larghezza, int altezza)
            throws IOException {
        assertThat(risposta.getStatus()).isEqualTo(200);
        assertThat(risposta.getContentType()).isEqualTo(MediaType.IMAGE_PNG_VALUE);
        assertThat(risposta.getHeader(HttpHeaders.CACHE_CONTROL)).contains("no-store").contains("private");
        assertThat(risposta.getHeader("Content-Security-Policy")).isEqualTo("default-src 'none'; sandbox");
        assertThat(risposta.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(risposta.getContentLength()).isEqualTo(risposta.getContentAsByteArray().length);
        BufferedImage immagine = ImageIO.read(new ByteArrayInputStream(risposta.getContentAsByteArray()));
        assertThat(immagine).as("un PNG leggibile").isNotNull();
        assertThat(immagine.getWidth()).isEqualTo(larghezza);
        assertThat(immagine.getHeight()).isEqualTo(altezza);
        return immagine;
    }

    /** Un A4 verticale con un quadrato rosso in alto a sinistra e un A4 orizzontale vuoto. */
    private static byte[] pdfDiDuePagine() throws IOException {
        try (PDDocument documento = new PDDocument(); ByteArrayOutputStream uscita = new ByteArrayOutputStream()) {
            PDPage prima = new PDPage(PDRectangle.A4);
            documento.addPage(prima);
            try (PDPageContentStream disegno = new PDPageContentStream(documento, prima)) {
                disegno.setNonStrokingColor(Color.RED);
                disegno.addRect(0, PDRectangle.A4.getHeight() - 36, 36, 36);
                disegno.fill();
            }
            documento.addPage(new PDPage(A4_ORIZZONTALE));
            documento.save(uscita);
            return uscita.toByteArray();
        }
    }
}
