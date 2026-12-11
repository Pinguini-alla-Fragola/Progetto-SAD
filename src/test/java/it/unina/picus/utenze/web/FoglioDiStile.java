package it.unina.picus.utenze.web;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import it.unina.picus.utenze.interno.dominio.TemaInterfaccia;

/**
 * Supporto dei test della #381: lettura minima di un foglio di stile di PICUS per ricavare i colori di ogni tema e
 * aspetto e le misure dei controlli del menu dell'account.
 *
 * Copre solo ciò che usano i fogli di PICUS: regole semplici anche dentro le media query, proprietà personalizzate,
 * var(--token) e light-dark(chiaro, scuro). I colori del tema predefinito stanno in :root; un altro tema ridefinisce
 * i suoi token in :root[data-tema="CODICE"]. Il contrasto segue la definizione di WCAG 2.2 (luminanza relativa
 * sRGB, rapporto (L1 + 0.05) / (L2 + 0.05)).
 */
final class FoglioDiStile {

    private static final Pattern COMMENTI = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern REGOLA = Pattern.compile("([^{}]+)\\{([^{}]*)}");
    private static final Pattern DICHIARAZIONE = Pattern.compile("([\\w-]+)\\s*:\\s*([^;]+?)\\s*(?:;|$)");
    private static final Pattern VAR = Pattern.compile("^var\\((--[\\w-]+)\\)$");
    private static final Pattern LIGHT_DARK = Pattern.compile("^light-dark\\((.+)\\)$");
    private static final Pattern ESADECIMALE = Pattern.compile("^#([0-9a-fA-F]{3}|[0-9a-fA-F]{6})$");

    /** Regole nell'ordine del foglio: selettore normalizzato e dichiarazioni. */
    private final List<Map.Entry<String, Map<String, String>>> regole;

    private FoglioDiStile(List<Map.Entry<String, Map<String, String>>> regole) {
        this.regole = regole;
    }

    /** Foglio servito dall'applicazione, letto dal classpath: per esempio {@code /css/picus.css}. */
    static FoglioDiStile risorsa(String percorso) {
        String completo = "static" + percorso;
        try (InputStream dati = FoglioDiStile.class.getClassLoader().getResourceAsStream(completo)) {
            if (dati == null) {
                throw new IllegalArgumentException("Foglio di stile assente: " + completo);
            }
            return di(new String(dati.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Foglio dal suo testo, per esempio come lo serve l'applicazione su HTTP. */
    static FoglioDiStile di(String css) {
        String pulito = COMMENTI.matcher(css).replaceAll("");
        List<Map.Entry<String, Map<String, String>>> regole = new ArrayList<>();
        Matcher regola = REGOLA.matcher(pulito);
        while (regola.find()) {
            String selettore = regola.group(1).strip().replaceAll("\\s+", " ");
            Map<String, String> dichiarazioni = new LinkedHashMap<>();
            Matcher dichiarazione = DICHIARAZIONE.matcher(regola.group(2));
            while (dichiarazione.find()) {
                dichiarazioni.put(dichiarazione.group(1), dichiarazione.group(2).strip());
            }
            regole.add(Map.entry(selettore, dichiarazioni));
        }
        return new FoglioDiStile(regole);
    }

    /** Dichiarazioni della prima regola con esattamente questo selettore, se c'è. */
    Optional<Map<String, String>> regola(String selettore) {
        return regole.stream().filter(r -> r.getKey().equals(selettore)).map(Map.Entry::getValue).findFirst();
    }

    /** Selettore del blocco con i token di un tema; il tema predefinito usa :root. */
    static String bloccoDelTema(TemaInterfaccia tema) {
        return tema == TemaInterfaccia.PREDEFINITO ? ":root" : ":root[data-tema=\"" + tema.name() + "\"]";
    }

    /**
     * Colore di un token come lo vede la pagina con questo tema e questo aspetto.
     *
     * @param tema tema scelto
     * @param scuro {@code true} per l'aspetto scuro, {@code false} per quello chiaro
     * @param token nome del token senza trattini iniziali, per esempio {@code color-deep}
     * @return colore esadecimale
     */
    String colore(TemaInterfaccia tema, boolean scuro, String token) {
        Map<String, String> valori = new LinkedHashMap<>(regola(":root").orElseThrow());
        if (tema != TemaInterfaccia.PREDEFINITO) {
            valori.putAll(regola(bloccoDelTema(tema)).orElseThrow(
                () -> new IllegalStateException("Nessun blocco di colori per il tema " + tema)));
        }
        return risolvi(valori, "--" + token, scuro, 0);
    }

    private static String risolvi(Map<String, String> token, String nome, boolean scuro, int profondita) {
        if (profondita > 10) {
            throw new IllegalStateException("Riferimenti circolari fra i token: " + nome);
        }
        String valore = token.get(nome);
        if (valore == null) {
            throw new IllegalStateException("Token non definito: " + nome);
        }
        return valoreRisolto(token, valore.strip(), scuro, profondita);
    }

    private static String valoreRisolto(Map<String, String> token, String valore, boolean scuro, int profondita) {
        Matcher riferimento = VAR.matcher(valore);
        if (riferimento.matches()) {
            return risolvi(token, riferimento.group(1), scuro, profondita + 1);
        }
        Matcher coppia = LIGHT_DARK.matcher(valore);
        if (coppia.matches()) {
            List<String> argomenti = argomenti(coppia.group(1));
            return valoreRisolto(token, argomenti.get(scuro ? 1 : 0).strip(), scuro, profondita + 1);
        }
        if (!ESADECIMALE.matcher(valore).matches()) {
            throw new IllegalStateException("Colore non esadecimale: " + valore);
        }
        return valore.toLowerCase();
    }

    /** Argomenti separati da virgole di primo livello: una var() o una funzione annidata resta intera. */
    private static List<String> argomenti(String interno) {
        List<String> argomenti = new ArrayList<>();
        int livello = 0;
        int inizio = 0;
        for (int i = 0; i < interno.length(); i++) {
            char c = interno.charAt(i);
            if (c == '(') {
                livello++;
            } else if (c == ')') {
                livello--;
            } else if (c == ',' && livello == 0) {
                argomenti.add(interno.substring(inizio, i));
                inizio = i + 1;
            }
        }
        argomenti.add(interno.substring(inizio));
        if (argomenti.size() != 2) {
            throw new IllegalStateException("light-dark() vuole due colori: " + interno);
        }
        return argomenti;
    }

    /** Rapporto di contrasto WCAG 2.2 fra due colori esadecimali, da 1 a 21. */
    static double contrasto(String primo, String secondo) {
        double a = luminanza(primo);
        double b = luminanza(secondo);
        return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    }

    private static double luminanza(String esadecimale) {
        String cifre = esadecimale.substring(1);
        if (cifre.length() == 3) {
            cifre = cifre.replaceAll("(.)", "$1$1");
        }
        double r = canale(Integer.parseInt(cifre.substring(0, 2), 16));
        double g = canale(Integer.parseInt(cifre.substring(2, 4), 16));
        double b = canale(Integer.parseInt(cifre.substring(4, 6), 16));
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double canale(int valore) {
        double c = valore / 255.0;
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** Lunghezza CSS in pixel, con 1rem = 16px: per esempio {@code 2.75rem} o {@code 40px}. */
    static double pixel(String lunghezza) {
        String valore = lunghezza.strip();
        if (valore.endsWith("rem")) {
            return Double.parseDouble(valore.substring(0, valore.length() - 3)) * 16;
        }
        if (valore.endsWith("px")) {
            return Double.parseDouble(valore.substring(0, valore.length() - 2));
        }
        throw new IllegalArgumentException("Lunghezza non gestita: " + lunghezza);
    }
}
