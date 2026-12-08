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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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
import it.unina.picus.monitoraggio.interno.dominio.Inquadramento;
import it.unina.picus.monitoraggio.interno.dominio.Livello;
import it.unina.picus.monitoraggio.interno.dominio.Nuclei;
import it.unina.picus.monitoraggio.interno.dominio.Scheda;
import it.unina.picus.monitoraggio.interno.dominio.SchedaSintesi;
import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;
import it.unina.picus.monitoraggio.interno.dominio.TipologiaContratto;
import it.unina.picus.monitoraggio.interno.dominio.TipologiaOperatore;
import it.unina.picus.monitoraggio.interno.dominio.TotaliTrimestre;
import it.unina.picus.monitoraggio.interno.dominio.TotaliTrimestre.OreTipologia;
import it.unina.picus.monitoraggio.interno.dominio.TotaliTrimestre.Somme;
import it.unina.picus.monitoraggio.interno.dominio.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.VersioneScheda;
import it.unina.picus.monitoraggio.interno.dominio.Voce;

/**
 * #365 · I file Excel scaricati dal Banco sono i modelli del committente compilati: cambiano solo le celle dei dati,
 * le X segnano le caselle scelte, le formule di controllo restano con il risultato già calcolato e ogni altra parte
 * del file, stili compresi, è quella del modello.
 */
@Tag("unit")
@DisplayName("File Excel del monitoraggio sui modelli del committente")
class FileExcelMonitoraggioTest {

    private static final String FOGLIO = "xl/worksheets/sheet1.xml";
    private static final Pattern CELLA = Pattern.compile(
            "<c r=\"([A-Z]{1,3}[0-9]{1,7})\"([^>]*?)(?:/>|>(.*?)</c>)", Pattern.DOTALL);
    private static final Trimestre TERZO = new Trimestre(2026, 3);
    private static final Attivita ATTIVITA = new Attivita(new Nuclei(24, 9, 3), new Destinatari(31, 27),
            new FasceEta(12, 9, 29, 8), new DiCui(4, 6, 9, 2));

    private final FileExcelMonitoraggio excel = new FileExcelMonitoraggio();

    private static Scheda scheda(TipoScheda tipo, Anagrafica anagrafica, DatiScheda dati) {
        return new Scheda(new SchedaSintesi(UUID.randomUUID(), UUID.randomUUID(), tipo, TERZO,
                Instant.parse("2026-10-05T08:00:00Z"), VersioneScheda.PRIMO_INVIO), anagrafica, dati);
    }

    private static Scheda operatore(String luogo, String ore) {
        Inquadramento inquadramento = new Inquadramento(luogo, LocalDate.of(1985, 8, 1),
                TipologiaOperatore.ASSISTENTE_SOCIALE, TipologiaContratto.PART_TIME_INDETERMINATO, Livello.D1,
                new BigDecimal("18.40"));
        return scheda(TipoScheda.OPERATORE, new Anagrafica("Marco", "Esposito", "SPSMRC85M01F839K"),
                new DatiScheda(inquadramento, new BigDecimal(ore), ATTIVITA));
    }

    @Test
    @DisplayName("La scheda di un operatore: anagrafica, X sulle caselle scelte, ore, costo e attività del trimestre")
    void schedaOperatore() {
        Map<String, String> celle = celle(excel.schedaOperatore(operatore("Napoli", "126.50")));

        assertThat(testo(celle, "B3")).isEqualTo("Marco");
        assertThat(testo(celle, "B4")).isEqualTo("Esposito");
        assertThat(testo(celle, "B5")).isEqualTo("Napoli");
        assertThat(testo(celle, "B6")).isEqualTo("01/08/1985");
        assertThat(testo(celle, "B7")).isEqualTo("SPSMRC85M01F839K");
        assertThat(testo(celle, "B12")).as("assistente sociale").isEqualTo("X");
        assertThat(celle.get("B14")).as("psicologo").isEqualTo("<c r=\"B14\" s=\"15\"/>");
        assertThat(testo(celle, "B23")).as("part time indeterminato").isEqualTo("X");
        assertThat(testo(celle, "B35")).as("livello D1").isEqualTo("X");
        assertThat(celle.get("B43")).isEqualTo("<c r=\"B43\" s=\"18\"><v>18.4</v></c>");
        assertThat(celle.get("B45")).as("ore con decimali: stile a due decimali")
                .isEqualTo("<c r=\"B45\" s=\"21\"><v>126.5</v></c>");
        assertThat(testo(celle, "B48")).isEqualTo("LUGLIO - AGOSTO - SETTEMBRE 2026");
        assertThat(numero(celle, "B51")).as("nuclei incontrati").isEqualTo("24");
        assertThat(numero(celle, "B53")).as("destinatari finali").isEqualTo("58");
        assertThat(numero(celle, "B55")).as("donne").isEqualTo("31");
        assertThat(numero(celle, "B62")).as("minori").isEqualTo("12");
        assertThat(numero(celle, "B79")).as("senza dimora").isEqualTo("2");
        assertThat(numero(celle, "B82")).as("nuclei verso servizi pubblici").isEqualTo("9");
        assertThat(celle.get("B59")).as("formula del modello con il risultato")
                .isEqualTo("<c r=\"B59\" s=\"8\"><f>SUM(B55:B57)</f><v>58</v></c>");
        assertThat(celle.get("B70")).isEqualTo("<c r=\"B70\" s=\"8\"><f>SUM(B62:B68)</f><v>58</v></c>");
    }

    @Test
    @DisplayName("Ore intere con lo stile del modello; senza livello nessuna X tra i livelli")
    void oreIntereESenzaLivello() {
        Inquadramento collaborazione = new Inquadramento("Napoli", LocalDate.of(1985, 8, 1),
                TipologiaOperatore.PSICOLOGO, TipologiaContratto.CO_CO_CO, null, BigDecimal.TEN);
        Scheda scheda = scheda(TipoScheda.OPERATORE, new Anagrafica("Anna", "Russo", "RSSNNA90A41F839X"),
                new DatiScheda(collaborazione, new BigDecimal("40.00"), ATTIVITA));

        Map<String, String> celle = celle(excel.schedaOperatore(scheda));

        assertThat(celle.get("B45")).isEqualTo("<c r=\"B45\" s=\"8\"><v>40</v></c>");
        assertThat(testo(celle, "B14")).isEqualTo("X");
        assertThat(testo(celle, "B26")).as("co.co.co.").isEqualTo("X");
        for (int riga = 34; riga < 34 + Livello.values().length; riga++) {
            assertThat(celle.get("B" + riga)).doesNotContain("<is>");
        }
    }

    @Test
    @DisplayName("Un testo resta un testo: niente formule, caratteri XML protetti, caratteri di controllo tolti")
    void testiSicuri() {
        Map<String, String> celle = celle(excel.schedaOperatore(operatore("=HYPERLINK(\"x\")<b>&\u0007", "1")));

        assertThat(celle.get("B5")).contains("t=\"inlineStr\"").doesNotContain("<f>")
                .contains("=HYPERLINK(&quot;x&quot;)&lt;b&gt;&amp;</t>");
    }

    @Test
    @DisplayName("Il resto del file è il modello, e due file con gli stessi dati sono identici")
    void restoDelModello() {
        byte[] file = excel.schedaOperatore(operatore("Napoli", "126.50"));
        Map<String, byte[]> parti = parti(new ByteArrayInputStream(file));
        Map<String, byte[]> modello = parti(getClass().getResourceAsStream("/modelli/monitoraggio/scheda-operatore.xlsx"));

        assertThat(parti.keySet()).containsExactlyElementsOf(modello.keySet());
        modello.forEach((nome, contenuto) -> {
            if (!FOGLIO.equals(nome)) {
                assertThat(parti.get(nome)).as(nome).isEqualTo(contenuto);
            }
        });
        assertThat(excel.schedaOperatore(operatore("Napoli", "126.50"))).isEqualTo(file);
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
    @DisplayName("I totali hanno operatori, OPT e la loro somma, più ore e costo per tipologia")
    void totali() {
        Map<Voce, Long> operatori = new HashMap<>();
        Map<Voce, Long> opt = new HashMap<>();
        for (Voce voce : Voce.values()) {
            operatori.put(voce, (long) voce.di(ATTIVITA));
            opt.put(voce, 1L);
        }
        TotaliTrimestre somme = new TotaliTrimestre(
                Map.of(TipoScheda.OPERATORE, new Somme(1, operatori), TipoScheda.OPT, new Somme(2, opt)),
                List.of(new OreTipologia(TipologiaOperatore.ASSISTENTE_SOCIALE, 1, new BigDecimal("126.50"),
                        new BigDecimal("2327.60"))));

        Map<String, String> celle = celle(excel.totali(TERZO, somme));

        assertThat(testo(celle, "B3")).isEqualTo("LUGLIO - AGOSTO - SETTEMBRE 2026");
        assertThat(List.of(numero(celle, "B6"), numero(celle, "C6"), numero(celle, "D6")))
                .containsExactly("1", "2", "3");
        assertThat(List.of(numero(celle, "B8"), numero(celle, "C8"), numero(celle, "D8")))
                .containsExactly("24", "1", "25");
        assertThat(celle.get("D16")).isEqualTo("<c r=\"D16\" s=\"8\"><f>SUM(D12:D14)</f><v>60</v></c>");
        assertThat(List.of(numero(celle, "B46"), numero(celle, "C46"), numero(celle, "D46")))
                .containsExactly("1", "126.5", "2327.6");
        assertThat(numero(celle, "B47")).as("tipologia senza schede").isEqualTo("0");
        assertThat(celle.get("D49")).isEqualTo("<c r=\"D49\" s=\"18\"><f>SUM(D46:D48)</f><v>2327.6</v></c>");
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

    private static Map<String, String> celle(byte[] file) {
        String foglio = new String(parti(new ByteArrayInputStream(file)).get(FOGLIO), StandardCharsets.UTF_8);
        Map<String, String> celle = new HashMap<>();
        Matcher cella = CELLA.matcher(foglio);
        while (cella.find()) {
            celle.put(cella.group(1), cella.group());
        }
        return celle;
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
