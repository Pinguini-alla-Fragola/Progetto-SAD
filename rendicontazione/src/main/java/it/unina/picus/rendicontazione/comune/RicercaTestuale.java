package it.unina.picus.rendicontazione.comune;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Ricerca libera negli elenchi, con la stessa regola di PICUS: il testo si divide in parole e ogni parola deve
 * comparire in almeno un campo della riga, senza distinguere maiuscole e accenti. Campo e parola passano dalla stessa
 * trasformazione: minuscolo, scomposizione Unicode (NFD), rimozione dei segni diacritici ({@link SegniDiacritici}) e
 * sigma finale greca resa come sigma ordinaria.
 */
public final class RicercaTestuale {

    /** Parole diverse ammesse in una ricerca: ognuna aggiunge una condizione alla query. */
    public static final int PAROLE_MASSIME = 10;

    /**
     * Segni tolti dopo la scomposizione, nella sintassi comune alle espressioni regolari di Java e di PostgreSQL: gli
     * stessi che i filtri delle pagine tolgono con {@code \p{Diacritic}}, comprese le vocali brevi dell'arabo e
     * i punti dell'ebraico.
     */
    static final String SEGNI_DIACRITICI = SegniDiacritici.CLASSE;

    /** Sigma finale greca: Java la produce in minuscolo a fine parola, PostgreSQL non sempre. Vale come sigma. */
    static final char SIGMA_FINALE = '\u03c2';

    /** Sigma greca ordinaria, che sostituisce la finale su entrambi i lati del confronto. */
    static final char SIGMA = '\u03c3';

    private static final Pattern SEGNI = Pattern.compile(SEGNI_DIACRITICI);

    private RicercaTestuale() {
    }

    /**
     * Parole da cercare, senza accenti e in minuscolo. Una parola contenuta in un'altra si scarta: chi trova la più
     * lunga trova anche lei.
     *
     * @param testo testo scritto dall'utente; vuoto per non filtrare
     * @return parole da cercare, nell'ordine in cui compaiono
     */
    public static List<String> termini(String testo) {
        List<String> parole = parole(testo);
        List<String> termini = new ArrayList<>();
        for (String parola : parole) {
            boolean compresa = parole.stream().anyMatch(altra -> altra.length() > parola.length() && altra.contains(parola));
            if (!compresa) {
                termini.add(parola);
            }
        }
        return List.copyOf(termini);
    }

    /**
     * Parole diverse del testo, senza accenti e in minuscolo.
     *
     * @param testo testo scritto dall'utente
     * @return parole diverse, nell'ordine in cui compaiono
     */
    public static List<String> parole(String testo) {
        if (testo == null || testo.isBlank()) {
            return List.of();
        }
        Set<String> parole = new LinkedHashSet<>(List.of(normalizza(testo).strip().split("(?U)\\s+")));
        return List.copyOf(parole);
    }

    /**
     * Dice se un testo calcolato fuori dal database, come l'etichetta di uno stato, contiene la parola cercata.
     *
     * @param testo testo mostrato nella riga
     * @param parola parola cercata
     * @return {@code true} se il testo contiene la parola, senza distinguere maiuscole e accenti
     */
    public static boolean contieneParola(String testo, String parola) {
        return normalizza(testo).contains(normalizza(parola));
    }

    private static String normalizza(String testo) {
        String scomposto = Normalizer.normalize(testo.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return SEGNI.matcher(scomposto).replaceAll("").replace(SIGMA_FINALE, SIGMA);
    }
}
