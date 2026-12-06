package it.unina.picus.utenze.interno.persistenza;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import it.unina.picus.utenze.interno.dominio.CatalogoLuoghiNascita;
import it.unina.picus.utenze.interno.dominio.LuogoNascita;

/**
 * Catalogo dei luoghi di nascita letto all'avvio da {@code catasto/luoghi-nascita.csv}: comuni anche soppressi e
 * Stati esteri, dalle tabelle dell'ANPR (fonte e aggiornamento in {@code catasto/LEGGIMI.md}). Sta in memoria.
 */
@Component
class CatalogoLuoghiNascitaCsv implements CatalogoLuoghiNascita {

    private static final String PERCORSO = "catasto/luoghi-nascita.csv";
    private static final String STATO_ESTERO = "S";

    private final Map<String, LuogoNascita> perCodice;
    private final List<Voce> voci;

    CatalogoLuoghiNascitaCsv() {
        Map<String, Voce> correnti = new HashMap<>();
        List<Voce> tutte = new ArrayList<>();
        try (var lettore = new BufferedReader(new InputStreamReader(new ClassPathResource(PERCORSO).getInputStream(),
                StandardCharsets.UTF_8))) {
            lettore.readLine();
            for (String riga = lettore.readLine(); riga != null; riga = lettore.readLine()) {
                String[] campi = riga.split(";", -1);
                var voce = new Voce(new LuogoNascita(campi[0], campi[1], STATO_ESTERO.equals(campi[2])),
                        campi[4], chiave(campi[1]));
                tutte.add(voce);
                correnti.merge(campi[0], voce, (a, b) -> a.al().compareTo(b.al()) >= 0 ? a : b);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Catalogo dei luoghi di nascita non leggibile", e);
        }
        perCodice = new HashMap<>();
        correnti.forEach((codice, voce) -> perCodice.put(codice, voce.luogo()));
        voci = List.copyOf(tutte);
    }

    @Override
    public Optional<LuogoNascita> perCodice(String codice) {
        return Optional.ofNullable(perCodice.get(codice));
    }

    @Override
    public List<LuogoNascita> cerca(String testo, int massimo) {
        String cercato = testo == null ? "" : chiave(testo);
        if (cercato.isEmpty() || massimo <= 0) {
            return List.of();
        }
        return voci.stream().filter(v -> v.chiave().contains(cercato))
                .sorted(Comparator.comparing((Voce v) -> !v.chiave().startsWith(cercato))
                        .thenComparing(v -> v.luogo().denominazione()))
                .map(v -> perCodice.get(v.luogo().codice())).distinct().limit(massimo).toList();
    }

    /** Minuscole senza accenti né apostrofi, per confrontare i nomi. */
    private static String chiave(String testo) {
        return Normalizer.normalize(testo, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", "").strip();
    }

    private record Voce(LuogoNascita luogo, String al, String chiave) {}
}
