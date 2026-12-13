package it.unina.picus.utenze.web;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.attoparser.dom.Element;

import it.unina.picus.shared.DocumentoHtml;
import it.unina.picus.utenze.interno.dominio.TemaInterfaccia;

/**
 * Supporto dei test della #381: lettura minima di un foglio di stile di PICUS per ricavare i colori di ogni tema e
 * aspetto e le misure dei controlli del menu dell'account.
 *
 * Copre solo ciò che usano i fogli di PICUS: regole semplici, anche dentro blocchi condizionali come @media,
 * proprietà personalizzate, var(--token) e light-dark(chiaro, scuro). I colori del tema predefinito stanno in :root;
 * un altro tema ridefinisce i suoi token in :root[data-tema="CODICE"]. Il contrasto segue la definizione di WCAG 2.2
 * (luminanza relativa sRGB, rapporto (L1 + 0.05) / (L2 + 0.05)).
 *
 * Il foglio si legge con una sola scansione carattere per carattere, senza espressioni regolari: graffe, punti e
 * virgola e due punti contano solo fuori da commenti, stringhe e parentesi, così url(), var() e light-dark()
 * restano interi. Un blocco senza graffa di chiusura viene scartato. Un gruppo di selettori separati da virgole,
 * come body[data-area], .workspace-navbar, vale per ognuno dei selettori del gruppo.
 *
 * Una pagina carica più fogli: diPagina li legge nell'ordine dei collegamenti del suo template e li unisce come un
 * foglio solo. Come nella cascata CSS, più regole con lo stesso selettore nello stesso contesto si uniscono in ordine
 * di sorgente, anche fra fogli diversi, e l'ultima dichiarazione di una proprietà vince. Il confronto è sul
 * selettore esatto: regole con selettori diversi che colpiscono lo stesso elemento, e quindi la specificità, non sono
 * considerate. Le regole dentro un blocco condizionale restano separate e si leggono indicando quel contesto.
 */
final class FoglioDiStile {

    private static final Pattern VAR = Pattern.compile("^var\\((--[\\w-]+)\\)$");
    private static final Pattern LIGHT_DARK = Pattern.compile("^light-dark\\((.+)\\)$");
    private static final Pattern ESADECIMALE = Pattern.compile("^#([0-9a-fA-F]{3}|[0-9a-fA-F]{6})$");

    /** Regola del foglio: blocchi che la contengono (dal più esterno), selettori del gruppo e dichiarazioni. */
    private record Regola(List<String> contesto, List<String> selettori, Map<String, String> dichiarazioni) {}

    /** Blocco aperto durante la scansione: il suo preludio e se contiene altri blocchi. */
    private static final class Aperto {
        private final String preludio;
        private boolean haFigli;

        private Aperto(String preludio) {
            this.preludio = preludio;
        }
    }

    /** Regole nell'ordine del foglio. */
    private final List<Regola> regole;

    private FoglioDiStile(List<Regola> regole) {
        this.regole = regole;
    }

    /** Foglio servito dall'applicazione, letto dal classpath: per esempio {@code /css/picus.css}. */
    static FoglioDiStile risorsa(String percorso) {
        return di(TemplateDiProva.risorsa("static" + percorso));
    }

    /**
     * Tutti i fogli che una pagina carica, uniti nell'ordine dei collegamenti rel="stylesheet" del suo template, per
     * esempio {@code banco/dashboard}. Solo i fogli locali in /css/ scritti come @{/css/...}.
     */
    static FoglioDiStile diPagina(String template) {
        return unione(fogliDellaPagina(template).stream().map(FoglioDiStile::risorsa).toArray(FoglioDiStile[]::new));
    }

    /** Percorsi dei fogli di stile collegati dal template, nell'ordine in cui la pagina li carica. */
    static List<String> fogliDellaPagina(String template) {
        DocumentoHtml pagina = DocumentoHtml.di(TemplateDiProva.risorsa("templates/" + template + ".html"));
        List<String> fogli = new ArrayList<>();
        for (Element link : pagina.tutti("link")) {
            String href = link.getAttributeValue("th:href");
            if ("stylesheet".equals(link.getAttributeValue("rel")) && href != null && href.startsWith("@{/css/")
                && href.endsWith("}")) {
                fogli.add(href.substring(2, href.length() - 1));
            }
        }
        if (fogli.isEmpty()) {
            throw new IllegalStateException("Il template " + template + " non collega fogli in /css/");
        }
        return List.copyOf(fogli);
    }

    /** Più fogli come li vede una pagina che li carica in questo ordine: le regole dei successivi vengono dopo. */
    static FoglioDiStile unione(FoglioDiStile... fogli) {
        List<Regola> regole = new ArrayList<>();
        for (FoglioDiStile foglio : fogli) {
            regole.addAll(foglio.regole);
        }
        return new FoglioDiStile(List.copyOf(regole));
    }

    /** Foglio dal suo testo. */
    static FoglioDiStile di(String css) {
        List<Regola> regole = new ArrayList<>();
        Deque<Aperto> aperti = new ArrayDeque<>();
        StringBuilder testo = new StringBuilder();
        char virgolette = 0;
        int parentesi = 0;
        int i = 0;
        while (i < css.length()) {
            char c = css.charAt(i);
            if (virgolette == 0 && c == '/' && i + 1 < css.length() && css.charAt(i + 1) == '*') {
                int fine = css.indexOf("*/", i + 2);
                i = fine < 0 ? css.length() : fine + 2;
                continue;
            }
            if (virgolette != 0) {
                testo.append(c);
                if (c == '\\' && i + 1 < css.length()) {
                    testo.append(css.charAt(++i));
                } else if (c == virgolette) {
                    virgolette = 0;
                }
            } else if (c == '"' || c == '\'') {
                virgolette = c;
                testo.append(c);
            } else if (c == '(' || c == ')') {
                parentesi = Math.max(0, parentesi + (c == '(' ? 1 : -1));
                testo.append(c);
            } else if (c == '{' && parentesi == 0) {
                if (!aperti.isEmpty()) {
                    aperti.peek().haFigli = true;
                }
                aperti.push(new Aperto(normalizza(dopoUltimoPuntoEVirgola(testo.toString()))));
                testo.setLength(0);
            } else if (c == '}' && parentesi == 0) {
                if (!aperti.isEmpty()) {
                    Aperto chiuso = aperti.pop();
                    if (!chiuso.haFigli) {
                        regole.add(new Regola(contesto(aperti), selettori(chiuso.preludio),
                            dichiarazioni(testo.toString())));
                    }
                }
                testo.setLength(0);
            } else {
                testo.append(c);
            }
            i++;
        }
        return new FoglioDiStile(List.copyOf(regole));
    }

    /**
     * Dichiarazioni del selettore fuori da ogni blocco condizionale, unite in ordine di sorgente: se il selettore
     * ricompare, da solo o dentro un gruppo, le sue proprietà si aggiungono e quelle ripetute prendono l'ultimo
     * valore.
     */
    Optional<Map<String, String>> regola(String selettore) {
        return regola(List.of(), selettore);
    }

    /**
     * Dichiarazioni del selettore dentro un contesto preciso, per esempio
     * {@code List.of("@media (max-width: 660px)")}, unite in ordine di sorgente.
     */
    Optional<Map<String, String>> regola(List<String> contesto, String selettore) {
        Map<String, String> unite = new LinkedHashMap<>();
        boolean trovata = false;
        for (Regola regola : regole) {
            if (regola.contesto().equals(contesto) && regola.selettori().contains(normalizza(selettore))) {
                unite.putAll(regola.dichiarazioni());
                trovata = true;
            }
        }
        return trovata ? Optional.of(Map.copyOf(unite)) : Optional.empty();
    }

    /** Preludi dei blocchi aperti, dal più esterno al più interno. */
    private static List<String> contesto(Deque<Aperto> aperti) {
        List<String> contesto = new ArrayList<>();
        aperti.descendingIterator().forEachRemaining(aperto -> contesto.add(aperto.preludio));
        return List.copyOf(contesto);
    }

    /**
     * Selettori di un gruppo, separati dalle virgole di primo livello: quelle dentro :is(), :not() o fra parentesi
     * quadre e virgolette restano nel selettore.
     */
    private static List<String> selettori(String preludio) {
        List<String> selettori = new ArrayList<>();
        int annidamento = 0;
        char virgolette = 0;
        int inizio = 0;
        int i = 0;
        while (i < preludio.length()) {
            char c = preludio.charAt(i);
            if (virgolette != 0) {
                if (c == '\\') {
                    i++;
                } else if (c == virgolette) {
                    virgolette = 0;
                }
            } else if (c == '"' || c == '\'') {
                virgolette = c;
            } else if (c == '(' || c == '[') {
                annidamento++;
            } else if (c == ')' || c == ']') {
                annidamento = Math.max(0, annidamento - 1);
            } else if (c == ',' && annidamento == 0) {
                selettori.add(normalizza(preludio.substring(inizio, i)));
                inizio = i + 1;
            }
            i++;
        }
        selettori.add(normalizza(preludio.substring(inizio)));
        selettori.removeIf(String::isEmpty);
        return List.copyOf(selettori);
    }

    /** Il preludio comincia dopo l'ultima istruzione chiusa da un punto e virgola, come un @import. */
    private static String dopoUltimoPuntoEVirgola(String testo) {
        List<String> parti = separa(testo);
        return parti.isEmpty() ? "" : parti.getLast();
    }

    /**
     * Dichiarazioni di un blocco: proprietà e valore separati al primo due punti, spazi ridotti dopo la separazione.
     */
    private static Map<String, String> dichiarazioni(String corpo) {
        Map<String, String> dichiarazioni = new LinkedHashMap<>();
        for (String dichiarazione : separa(corpo)) {
            int duePunti = dichiarazione.indexOf(':');
            if (duePunti <= 0) {
                continue;
            }
            String proprieta = dichiarazione.substring(0, duePunti).strip();
            String valore = normalizza(dichiarazione.substring(duePunti + 1));
            if (!proprieta.isEmpty() && !valore.isEmpty()) {
                dichiarazioni.put(proprieta, valore);
            }
        }
        return dichiarazioni;
    }

    /** Parti separate dai punti e virgola di primo livello, fuori da parentesi e stringhe; l'ultima può non averlo. */
    private static List<String> separa(String testo) {
        List<String> parti = new ArrayList<>();
        int parentesi = 0;
        char virgolette = 0;
        int inizio = 0;
        int i = 0;
        while (i < testo.length()) {
            char c = testo.charAt(i);
            if (virgolette != 0) {
                if (c == '\\') {
                    i++;
                } else if (c == virgolette) {
                    virgolette = 0;
                }
            } else if (c == '"' || c == '\'') {
                virgolette = c;
            } else if (c == '(') {
                parentesi++;
            } else if (c == ')') {
                parentesi = Math.max(0, parentesi - 1);
            } else if (c == ';' && parentesi == 0) {
                parti.add(testo.substring(inizio, i));
                inizio = i + 1;
            }
            i++;
        }
        parti.add(testo.substring(inizio));
        parti.removeIf(String::isBlank);
        return parti;
    }

    /** Spazi iniziali e finali tolti, sequenze di spazi, tabulazioni e a capo ridotte a uno spazio. */
    private static String normalizza(String testo) {
        StringBuilder risultato = new StringBuilder(testo.length());
        boolean spazio = false;
        for (int i = 0; i < testo.length(); i++) {
            char c = testo.charAt(i);
            if (Character.isWhitespace(c)) {
                spazio = !risultato.isEmpty();
            } else {
                if (spazio) {
                    risultato.append(' ');
                    spazio = false;
                }
                risultato.append(c);
            }
        }
        return risultato.toString();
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
