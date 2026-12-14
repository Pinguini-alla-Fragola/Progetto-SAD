package it.unina.picus.shared;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;

/**
 * Ricerca libera negli elenchi, con la stessa regola che la pagina applicava alle righe caricate: il testo si divide
 * in parole e ogni parola deve comparire in almeno un campo della riga, senza distinguere maiuscole e accenti. I
 * caratteri speciali di {@code like} scritti dall'utente restano letterali.
 *
 * <p>Campo e parola passano dalla stessa trasformazione: minuscolo, scomposizione Unicode (NFD), rimozione dei segni
 * diacritici (gli stessi del filtro delle pagine, elencati in {@link SegniDiacritici}) e sigma finale greca resa come
 * sigma ordinaria. Così un nome salvato con la lettera accentata unica ({@code ó}) e lo stesso nome salvato come
 * lettera seguita dall'accento combinante si trovano entrambi, {@code ΝΙΚΟΣ} si trova cercando {@code ΝΙΚΟΣ} o
 * {@code Νίκος} e {@code مُحَمَّد} cercando {@code محمد}. Nel database la trasformazione è la funzione HQL
 * {@code senza_accenti}, registrata da {@link FunzioniRicercaTestuale}, e si applica sia al campo sia al modello: il
 * confronto non dipende da come Java e PostgreSQL portano in minuscolo le stesse lettere.
 */
public final class RicercaTestuale {

    /** Parole diverse ammesse in una ricerca: ognuna aggiunge una condizione alla query. */
    public static final int PAROLE_MASSIME = 10;

    /** Funzione HQL che porta un campo in minuscolo, scomposto e senza segni diacritici. */
    static final String FUNZIONE = "senza_accenti";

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
    private static final char ESCAPE = '!';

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
     * Modello da confrontare con la condizione di {@link #contiene(String, String)}.
     *
     * @param termine parola da cercare
     * @return modello che trova la parola in qualsiasi posizione
     */
    public static String modello(String termine) {
        String letterale = normalizza(termine)
                .replace("!", "!!").replace("%", "!%").replace("_", "!_");
        return "%" + letterale + "%";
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

    /**
     * Condizione HQL vera se il campo contiene il modello del parametro. Campo e modello passano dalla stessa funzione
     * {@code senza_accenti} del database; i caratteri di escape non cambiano.
     *
     * @param campo espressione HQL di tipo testo
     * @param parametro nome del parametro che riceve {@link #modello(String)}
     * @return condizione da inserire nella clausola {@code where}
     */
    public static String contiene(String campo, String parametro) {
        return FUNZIONE + "(" + campo + ") like " + FUNZIONE + "(:" + parametro + ") escape '" + ESCAPE + "'";
    }

    /**
     * Condizione SQL nativa vera se la colonna contiene il modello del parametro, con la stessa trasformazione della
     * funzione HQL {@code senza_accenti}: per le letture scritte con SQL esplicito.
     *
     * @param colonna espressione SQL di tipo testo, scritta dal codice e mai dall'utente
     * @param parametro nome del parametro che riceve {@link #modello(String)}
     * @return condizione da inserire nella clausola {@code where}
     */
    public static String contieneSql(String colonna, String parametro) {
        return senzaAccentiSql(colonna) + " like " + senzaAccentiSql(":" + parametro) + " escape '" + ESCAPE + "'";
    }

    /**
     * Espressione SQL che porta un testo in minuscolo, scomposto e senza segni diacritici.
     *
     * @param espressione espressione SQL di tipo testo, o {@code ?1} per il modello della funzione HQL
     * @return l'espressione trasformata
     */
    static String senzaAccentiSql(String espressione) {
        return "regexp_replace(translate(normalize(lower(" + espressione + "), NFD), '" + SIGMA_FINALE + "', '"
                + SIGMA + "'), '" + SEGNI_DIACRITICI + "', '', 'g')";
    }

    /**
     * Condizione JPA Criteria vera se il campo contiene il termine, con la stessa regola di
     * {@link #contiene(String, String)}.
     *
     * @param criteri costruttore della query
     * @param campo espressione di tipo testo
     * @param termine parola da cercare, una di {@link #termini(String)}
     * @return condizione da aggiungere alla query
     */
    public static Predicate contiene(CriteriaBuilder criteri, Expression<String> campo, String termine) {
        return criteri.like(criteri.function(FUNZIONE, String.class, campo),
                criteri.function(FUNZIONE, String.class, criteri.literal(modello(termine))), ESCAPE);
    }

    private static String normalizza(String testo) {
        String scomposto = Normalizer.normalize(testo.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return SEGNI.matcher(scomposto).replaceAll("").replace(SIGMA_FINALE, SIGMA);
    }
}
