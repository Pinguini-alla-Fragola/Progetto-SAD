package it.unina.picus.monitoraggio.interno.esportazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.ToLongFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.monitoraggio.interno.dominio.Anagrafica;
import it.unina.picus.monitoraggio.interno.dominio.Attivita;
import it.unina.picus.monitoraggio.interno.dominio.DatiScheda;
import it.unina.picus.monitoraggio.interno.dominio.Destinatari;
import it.unina.picus.monitoraggio.interno.dominio.DiCui;
import it.unina.picus.monitoraggio.interno.dominio.FasceEta;
import it.unina.picus.monitoraggio.interno.dominio.FiguraProfessionale;
import it.unina.picus.monitoraggio.interno.dominio.FigureDiProva;
import it.unina.picus.monitoraggio.interno.dominio.Inquadramento;
import it.unina.picus.monitoraggio.interno.dominio.Livello;
import it.unina.picus.monitoraggio.interno.dominio.Nuclei;
import it.unina.picus.monitoraggio.interno.dominio.OreFigura;
import it.unina.picus.monitoraggio.interno.dominio.Scheda;
import it.unina.picus.monitoraggio.interno.dominio.SchedaSintesi;
import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;
import it.unina.picus.monitoraggio.interno.dominio.TipologiaContratto;
import it.unina.picus.monitoraggio.interno.dominio.TotaliTrimestre;
import it.unina.picus.monitoraggio.interno.dominio.TotaliTrimestre.Somme;
import it.unina.picus.monitoraggio.interno.dominio.TotaliTrimestre.TotaleFigura;
import it.unina.picus.monitoraggio.interno.dominio.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.VersioneScheda;
import it.unina.picus.monitoraggio.interno.dominio.Voce;

/**
 * #365 · I file Excel scaricati dal Banco sono i modelli del committente compilati: cambiano solo le celle dei dati,
 * le X segnano le caselle scelte, le formule di controllo restano con il risultato già calcolato e ogni altra parte
 * del file, stili compresi, è quella del modello. Le figure professionali sono quelle dell'elenco del Banco: con più o
 * meno figure delle tre del modello, le righe sotto scorrono insieme a formule, unioni e interruzione di pagina.
 */
@Tag("unit")
@DisplayName("File Excel del monitoraggio sui modelli del committente")
class FileExcelMonitoraggioTest {

    private static final String FOGLIO = "xl/worksheets/sheet1.xml";
    private static final String CATENA = "xl/calcChain.xml";
    private static final List<FiguraProfessionale> MODELLO = FigureDiProva.delModello();
    private static final FiguraProfessionale EDUCATORE = new FiguraProfessionale(UUID.randomUUID(),
            "Educatore professionale", true);
    private static final FiguraProfessionale MEDIATORE_LINGUISTICO = new FiguraProfessionale(UUID.randomUUID(),
            "Mediatore linguistico", true);
    private static final Pattern CELLA = Pattern.compile(
            "<c r=\"([A-Z]{1,3}[0-9]{1,7})\"([^>]*?)(?:/>|>(.*?)</c>)", Pattern.DOTALL);
    private static final String MODELLO_OPERATORE = "/modelli/monitoraggio/scheda-operatore.xlsx";
    /** Prima riga delle caselle dei livelli nella scheda di un operatore. */
    private static final int PRIMA_RIGA_LIVELLI = 34;
    private static final Trimestre TERZO = new Trimestre(2026, 3);
    private static final LocalDate NATO_NEL_1985 = LocalDate.of(1985, 8, 1);
    private static final Attivita ATTIVITA = new Attivita(new Nuclei(24, 9, 3), new Destinatari(31, 27),
            new FasceEta(12, 9, 29, 8), new DiCui(4, 6, 9, 2));

    private final FileExcelMonitoraggio excel = new FileExcelMonitoraggio();

    private static Scheda scheda(TipoScheda tipo, Anagrafica anagrafica, DatiScheda dati) {
        return new Scheda(new SchedaSintesi(UUID.randomUUID(), UUID.randomUUID(), tipo, TERZO,
                Instant.parse("2026-10-05T08:00:00Z"), VersioneScheda.PRIMO_INVIO), anagrafica, dati);
    }

    private static Scheda operatore(String luogo, String ore) {
        return operatore(luogo, new OreFigura(FigureDiProva.ASSISTENTE_SOCIALE, "Assistente sociale",
                new BigDecimal(ore)));
    }

    private static Scheda operatore(String luogo, OreFigura... figure) {
        Inquadramento inquadramento = new Inquadramento(luogo, NATO_NEL_1985,
                TipologiaContratto.PART_TIME_INDETERMINATO, Livello.D1, new BigDecimal("18.40"));
        return scheda(TipoScheda.OPERATORE, new Anagrafica("Marco", "Esposito", "SPSMRC85M01F839K"),
                new DatiScheda(inquadramento, List.of(figure), ATTIVITA));
    }

    private static OreFigura ore(FiguraProfessionale figura, String ore) {
        return new OreFigura(figura.id(), figura.nome(), new BigDecimal(ore));
    }

    @Test
    @DisplayName("La scheda di un operatore: anagrafica, X sulle caselle scelte, ore, costo e attività del trimestre")
    void schedaOperatore() {
        Map<String, String> celle = celle(excel.schedaOperatore(operatore("Napoli", "126.50"), MODELLO));

        assertThat(testi(celle, "B3", "B4", "B5", "B6", "B7")).as("anagrafica")
                .containsExactly("Marco", "Esposito", "Napoli", "01/08/1985", "SPSMRC85M01F839K");
        assertThat(testi(celle, "A12", "A14", "A16")).as("figure dell'elenco, come le scrive il modello")
                .containsExactly("ASSISTENTE SOCIALE", "PSICOLOGO", "MEDIATORE SOCIO CULTURALE");
        assertThat(testi(celle, "B12", "C12")).as("assistente sociale con le sue ore")
                .containsExactly("X", "126,5 ore");
        assertThat(celle.get("B14")).as("psicologo").isEqualTo("<c r=\"B14\" s=\"15\"/>");
        assertThat(celle.get("C14")).as("nessuna ora accanto a una figura non dichiarata").isEqualTo("<c r=\"C14\"/>");
        assertThat(testo(celle, "B23")).as("part time indeterminato").isEqualTo("X");
        assertThat(testo(celle, "B35")).as("livello D1").isEqualTo("X");
        assertThat(celle.get("B43")).isEqualTo("<c r=\"B43\" s=\"18\"><v>18.4</v></c>");
        assertThat(celle.get("B45")).as("ore con decimali: stile a due decimali")
                .isEqualTo("<c r=\"B45\" s=\"21\"><v>126.5</v></c>");
        assertThat(testo(celle, "B48")).isEqualTo("LUGLIO - AGOSTO - SETTEMBRE 2026");
        assertThat(numeri(celle, "B51", "B53", "B55", "B62", "B79", "B82"))
                .as("nuclei incontrati, destinatari finali, donne, minori, senza dimora, nuclei verso servizi pubblici")
                .containsExactly("24", "58", "31", "12", "2", "9");
        assertThat(celle.get("B59")).as("formula del modello con il risultato")
                .isEqualTo("<c r=\"B59\" s=\"8\"><f>SUM(B55:B57)</f><v>58</v></c>");
        assertThat(celle.get("B70")).isEqualTo("<c r=\"B70\" s=\"8\"><f>SUM(B62:B68)</f><v>58</v></c>");
    }

    @Test
    @DisplayName("Ore intere con lo stile del modello; senza livello nessuna X tra i livelli")
    void oreIntereESenzaLivello() {
        Inquadramento collaborazione = new Inquadramento("Napoli", NATO_NEL_1985, TipologiaContratto.CO_CO_CO, null,
                BigDecimal.TEN);
        Scheda scheda = scheda(TipoScheda.OPERATORE, new Anagrafica("Anna", "Russo", "RSSNNA90A41F839X"),
                new DatiScheda(collaborazione, List.of(ore(MODELLO.get(1), "40.00")), ATTIVITA));

        Map<String, String> celle = celle(excel.schedaOperatore(scheda, MODELLO));

        assertThat(celle.get("B45")).isEqualTo("<c r=\"B45\" s=\"8\"><v>40</v></c>");
        assertThat(testi(celle, "B14", "C14")).containsExactly("X", "40 ore");
        assertThat(testo(celle, "B26")).as("co.co.co.").isEqualTo("X");
        assertThat(IntStream.range(PRIMA_RIGA_LIVELLI, PRIMA_RIGA_LIVELLI + Livello.values().length)
                .mapToObj(riga -> celle.get("B" + riga))).as("nessuna X tra i livelli")
                .allSatisfy(cella -> assertThat(cella).doesNotContain("<is>"));
    }

    @Test
    @DisplayName("Un testo resta un testo: niente formule, caratteri XML protetti, caratteri di controllo tolti")
    void testiSicuri() {
        Map<String, String> celle = celle(
                excel.schedaOperatore(operatore("=HYPERLINK(\"x\")<b>&\u0007", "1"), MODELLO));

        assertThat(celle.get("B5")).contains("t=\"inlineStr\"").doesNotContain("<f>")
                .contains("=HYPERLINK(&quot;x&quot;)&lt;b&gt;&amp;</t>");
    }

    @Test
    @DisplayName("Il resto del file è il modello, e due file con gli stessi dati sono identici")
    void restoDelModello() {
        byte[] file = excel.schedaOperatore(operatore("Napoli", "126.50"), MODELLO);
        Map<String, byte[]> parti = parti(new ByteArrayInputStream(file));
        Map<String, byte[]> modello = parti(getClass().getResourceAsStream(MODELLO_OPERATORE));

        assertThat(parti.keySet()).containsExactlyElementsOf(modello.keySet());
        parti.remove(FOGLIO);
        modello.remove(FOGLIO);
        assertThat(parti).as("parti diverse dal foglio dei dati").usingRecursiveComparison().isEqualTo(modello);
        assertThat(excel.schedaOperatore(operatore("Napoli", "126.50"), MODELLO)).isEqualTo(file);
    }

    @Test
    @DisplayName("Con cinque figure le due in più hanno la loro riga e tutto ciò che sta sotto scende di quattro righe")
    void piuFigureDelModello() {
        List<FiguraProfessionale> figure = List.of(MODELLO.get(0), MODELLO.get(1), MODELLO.get(2), EDUCATORE,
                MEDIATORE_LINGUISTICO);
        byte[] file = excel.schedaOperatore(operatore("Napoli", ore(MODELLO.get(1), "20"), ore(EDUCATORE, "1"),
                ore(MEDIATORE_LINGUISTICO, "12.25")), figure);
        Map<String, String> celle = celle(file);
        String foglio = parte(file, FOGLIO);

        assertThat(testi(celle, "A18", "B18", "C18", "A20", "B20", "C20")).as("le figure aggiunte, con X e ore")
                .containsExactly("EDUCATORE PROFESSIONALE", "X", "1 ora", "MEDIATORE LINGUISTICO", "X", "12,25 ore");
        assertThat(celle.get("B19")).as("riga di separazione copiata dal modello").isEqualTo("<c r=\"B19\" s=\"16\"/>");
        assertThat(testo(celle, "B52")).as("trimestre").isEqualTo("LUGLIO - AGOSTO - SETTEMBRE 2026");
        assertThat(celle.get("B49")).as("ore del trimestre, somma delle figure")
                .isEqualTo("<c r=\"B49\" s=\"21\"><v>33.25</v></c>");
        assertThat(testi(celle, "B27", "B39")).as("part time indeterminato e livello D1, quattro righe più sotto")
                .containsExactly("X", "X");
        assertThat(celle.get("B63")).isEqualTo("<c r=\"B63\" s=\"8\"><f>SUM(B59:B61)</f><v>58</v></c>");
        assertThat(celle.get("B74")).isEqualTo("<c r=\"B74\" s=\"8\"><f>SUM(B66:B72)</f><v>58</v></c>");
        assertThat(foglio).contains("<dimension ref=\"A1:C93\"/>", "<mergeCell ref=\"B52:C52\"/>",
                "<mergeCell ref=\"B3:C3\"/>", "<brk id=\"51\"", "activeCell=\"B55\" sqref=\"B55\"");
        assertThat(parte(file, CATENA)).contains("<c r=\"B74\" i=\"1\" l=\"1\"/><c r=\"B63\" i=\"1\"/>");
    }

    @Test
    @DisplayName("Con due sole figure nell'elenco la terza riga del modello sparisce e tutto risale di due righe")
    void menoFigureDelModello() {
        byte[] file = excel.schedaOperatore(operatore("Napoli", ore(MODELLO.get(2), "8")),
                List.of(MODELLO.get(0), MODELLO.get(2)));
        Map<String, String> celle = celle(file);

        assertThat(testi(celle, "A12", "A14", "B14", "C14"))
                .containsExactly("ASSISTENTE SOCIALE", "MEDIATORE SOCIO CULTURALE", "X", "8 ore");
        assertThat(celle).as("ultime righe del modello, due più su").containsKeys("A85", "A87")
                .doesNotContainKey("A89");
        assertThat(testo(celle, "B46")).as("trimestre, due righe più su").isEqualTo("LUGLIO - AGOSTO - SETTEMBRE 2026");
        assertThat(celle.get("B57")).isEqualTo("<c r=\"B57\" s=\"8\"><f>SUM(B53:B55)</f><v>58</v></c>");
        assertThat(parte(file, FOGLIO)).contains("<dimension ref=\"A1:C87\"/>", "<mergeCell ref=\"B46:C46\"/>",
                "<brk id=\"45\"");
    }

    @Test
    @DisplayName("Le ore come le legge una persona: «1 ora», poi il numero con la virgola dei decimali")
    void testoDelleOre() {
        assertThat(List.of("1", "1.00", "2", "0.5", "12.50", "1234.75")).map(BigDecimal::new)
                .map(FileExcelMonitoraggio::testoOre)
                .containsExactly("1 ora", "1 ora", "2 ore", "0,5 ore", "12,5 ore", "1.234,75 ore");
    }

    @Test
    @DisplayName("La scheda di un'OPT ha denominazione, codice della struttura, trimestre e attività")
    void schedaOpt() {
        Scheda scheda = scheda(TipoScheda.OPT, null, new DatiScheda(null, null, ATTIVITA));

        Map<String, String> celle = celle(excel.schedaOpt(scheda, "OPT Aurora", null));

        assertThat(testo(celle, "B3")).isEqualTo("OPT Aurora");
        assertThat(celle.get("B4")).as("codice non registrato: cella vuota").isEqualTo("<c r=\"B4\" s=\"20\"/>");
        assertThat(testo(celle, "B6")).isEqualTo("LUGLIO - AGOSTO - SETTEMBRE 2026");
        assertThat(numero(celle, "B9")).isEqualTo("24");
        assertThat(celle.get("B17")).isEqualTo("<c r=\"B17\" s=\"8\"><f>SUM(B13:B15)</f><v>58</v></c>");
        assertThat(numero(celle, "B42")).as("nuclei verso servizi privati").isEqualTo("3");
    }

    @Test
    @DisplayName("I totali hanno operatori, OPT e la loro somma, più ore e costo per figura professionale")
    void totali() {
        TotaliTrimestre somme = totali(1, List.of(
                new TotaleFigura(FigureDiProva.ASSISTENTE_SOCIALE, "Assistente sociale", 1,
                        new BigDecimal("126.50"), new BigDecimal("2327.60")),
                TotaleFigura.nessuna(MODELLO.get(1)), TotaleFigura.nessuna(MODELLO.get(2))));

        Map<String, String> celle = celle(excel.totali(TERZO, somme));

        assertThat(testo(celle, "B3")).isEqualTo("LUGLIO - AGOSTO - SETTEMBRE 2026");
        assertThat(numeri(celle, "B6", "C6", "D6")).as("schede").containsExactly("1", "2", "3");
        assertThat(numeri(celle, "B8", "C8", "D8")).as("nuclei incontrati").containsExactly("24", "1", "25");
        assertThat(celle.get("D16")).isEqualTo("<c r=\"D16\" s=\"8\"><f>SUM(D12:D14)</f><v>60</v></c>");
        assertThat(numeri(celle, "B46", "C46", "D46")).as("assistenti sociali: schede, ore e costo")
                .containsExactly("1", "126.5", "2327.6");
        assertThat(testi(celle, "A46", "A47", "A48"))
                .containsExactly("ASSISTENTE SOCIALE", "PSICOLOGO", "MEDIATORE SOCIO CULTURALE");
        assertThat(numero(celle, "B47")).as("figura senza schede").isEqualTo("0");
        assertThat(celle.get("B49")).as("schede degli operatori, non la somma delle righe")
                .isEqualTo("<c r=\"B49\" s=\"7\"><f>B6</f><v>1</v></c>");
        assertThat(celle.get("D49")).isEqualTo("<c r=\"D49\" s=\"18\"><f>SUM(D46:D48)</f><v>2327.6</v></c>");
    }

    @Test
    @DisplayName("Nei totali una scheda con due figure conta in due righe, ma una volta sola nel totale")
    void totaliConPiuFigure() {
        TotaliTrimestre somme = totali(2, List.of(
                new TotaleFigura(FigureDiProva.ASSISTENTE_SOCIALE, "Assistente sociale", 2, new BigDecimal("30"),
                        new BigDecimal("600")),
                TotaleFigura.nessuna(MODELLO.get(1)), TotaleFigura.nessuna(MODELLO.get(2)),
                new TotaleFigura(EDUCATORE.id(), EDUCATORE.nome(), 1, new BigDecimal("10"), new BigDecimal("150"))));

        byte[] file = excel.totali(TERZO, somme);
        Map<String, String> celle = celle(file);

        assertThat(testo(celle, "A49")).isEqualTo("EDUCATORE PROFESSIONALE");
        assertThat(numeri(celle, "B49", "C49", "D49")).containsExactly("1", "10", "150");
        assertThat(celle.get("A50")).contains("<t>TOTALE</t>");
        assertThat(celle.get("B50")).isEqualTo("<c r=\"B50\" s=\"7\"><f>B6</f><v>2</v></c>");
        assertThat(celle.get("C50")).isEqualTo("<c r=\"C50\" s=\"21\"><f>SUM(C46:C49)</f><v>40</v></c>");
        assertThat(celle.get("D50")).isEqualTo("<c r=\"D50\" s=\"18\"><f>SUM(D46:D49)</f><v>750</v></c>");
        assertThat(parte(file, FOGLIO)).contains("<dimension ref=\"A1:D50\"/>");
        assertThat(parte(file, CATENA)).contains("<c r=\"B50\" i=\"1\"/>").doesNotContain("\"B49\"");
    }

    @Test
    @DisplayName("Senza figure i totali hanno una riga vuota e il totale a zero")
    void totaliSenzaFigure() {
        Map<String, String> celle = celle(excel.totali(TERZO, totali(0, List.of())));

        assertThat(celle.get("A46")).isEqualTo("<c r=\"A46\"/>");
        assertThat(celle.get("A47")).contains("<t>TOTALE</t>");
        assertThat(celle.get("C47")).isEqualTo("<c r=\"C47\" s=\"21\"><f>SUM(C46:C46)</f><v>0</v></c>");
    }

    private static TotaliTrimestre totali(long schedeOperatori, List<TotaleFigura> figure) {
        Map<Voce, Long> operatori = perVoce(voce -> voce.di(ATTIVITA));
        Map<Voce, Long> opt = perVoce(voce -> 1L);
        return new TotaliTrimestre(Map.of(TipoScheda.OPERATORE, new Somme(schedeOperatori, operatori), TipoScheda.OPT,
                new Somme(2, opt)), figure);
    }

    @Test
    @DisplayName("Una cella che il modello non ha è un errore del programma, non un file a metà")
    void cellaAssente() {
        ModelloXlsx modello = ModelloXlsx.carica("/modelli/monitoraggio/conteggi-opt.xlsx");

        assertThatThrownBy(() -> modello.compila().testo("ZZ999", "x").file())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("ZZ999");
        assertThatThrownBy(() -> ModelloXlsx.carica("/modelli/monitoraggio/assente.xlsx"))
                .isInstanceOf(IllegalStateException.class);
    }

    private static String parte(byte[] file, String nome) {
        return new String(parti(new ByteArrayInputStream(file)).get(nome), StandardCharsets.UTF_8);
    }

    private static Map<String, String> celle(byte[] file) {
        String foglio = parte(file, FOGLIO);
        Map<String, String> celle = new HashMap<>();
        Matcher cella = CELLA.matcher(foglio);
        while (cella.find()) {
            celle.put(cella.group(1), cella.group());
        }
        return celle;
    }

    private static Map<Voce, Long> perVoce(ToLongFunction<Voce> valore) {
        return Arrays.stream(Voce.values()).collect(Collectors.toMap(voce -> voce, valore::applyAsLong));
    }

    private static List<String> testi(Map<String, String> celle, String... riferimenti) {
        return Arrays.stream(riferimenti).map(riferimento -> testo(celle, riferimento)).toList();
    }

    private static List<String> numeri(Map<String, String> celle, String... riferimenti) {
        return Arrays.stream(riferimenti).map(riferimento -> numero(celle, riferimento)).toList();
    }

    private static String testo(Map<String, String> celle, String riferimento) {
        Matcher testo = Pattern.compile("t=\"inlineStr\"><is><t xml:space=\"preserve\">(.*)</t></is>")
                .matcher(celle.get(riferimento));
        assertThat(testo.find()).as("testo in %s: %s", riferimento, celle.get(riferimento)).isTrue();
        return testo.group(1);
    }

    private static String numero(Map<String, String> celle, String riferimento) {
        Matcher numero = Pattern.compile("<v>([^<]*)</v>").matcher(celle.get(riferimento));
        assertThat(numero.find()).as("numero in %s: %s", riferimento, celle.get(riferimento)).isTrue();
        return numero.group(1);
    }

    private static Map<String, byte[]> parti(InputStream file) {
        Map<String, byte[]> parti = new LinkedHashMap<>();
        try (ZipInputStream archivio = new ZipInputStream(file)) {
            for (ZipEntry voce = archivio.getNextEntry(); voce != null; voce = archivio.getNextEntry()) {
                parti.put(voce.getName(), archivio.readAllBytes());
            }
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        return parti;
    }
}
