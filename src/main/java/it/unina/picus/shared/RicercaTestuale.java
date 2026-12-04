package it.unina.picus.shared;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Ricerca libera negli elenchi, con la stessa regola che la pagina applicava alle righe caricate: il testo si divide
 * in parole e ogni parola deve comparire in almeno un campo della riga, senza distinguere maiuscole e accenti. I
 * caratteri speciali di {@code like} scritti dall'utente restano letterali.
 *
 * <p>Le parole si confrontano con {@link #contiene(String, String)}, che toglie gli accenti dal campo con
 * {@code translate}, e con il modello di {@link #modello(String)}, che li toglie dalla parola con la stessa tabella.
 */
public final class RicercaTestuale {

    /** Parole diverse ammesse in una ricerca: ognuna aggiunge una condizione alla query. */
    public static final int PAROLE_MASSIME = 10;

    private static final char ESCAPE = '!';
    private static final String CON_ACCENTI;
    private static final String SENZA_ACCENTI;

    static {
        StringBuilder con = new StringBuilder();
        StringBuilder senza = new StringBuilder();
        for (char lettera = 'À'; lettera <= 'ɏ'; lettera++) {
            String scomposta = Normalizer.normalize(String.valueOf(lettera), Normalizer.Form.NFD);
            char base = scomposta.charAt(0);
            if (scomposta.length() > 1 && base < 128 && Character.isLetter(base)
                    && scomposta.substring(1).chars().allMatch(c -> Character.getType(c) == Character.NON_SPACING_MARK)) {
                con.append(lettera);
                senza.append(Character.toLowerCase(base));
            }
        }
        CON_ACCENTI = con.toString();
        SENZA_ACCENTI = senza.toString();
    }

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
     * Condizione HQL vera se il campo, senza accenti e in minuscolo, contiene il modello del parametro. Hibernate non
     * conosce il tipo restituito da {@code translate}: il {@code cast} lo dichiara testo per {@code like}.
     *
     * @param campo espressione HQL di tipo testo
     * @param parametro nome del parametro che riceve {@link #modello(String)}
     * @return condizione da inserire nella clausola {@code where}
     */
    public static String contiene(String campo, String parametro) {
        return "cast(function('translate', lower(" + campo + "), '" + CON_ACCENTI + "', '" + SENZA_ACCENTI
                + "') as String) like :" + parametro + " escape '" + ESCAPE + "'";
    }

    private static String normalizza(String testo) {
        String composto = Normalizer.normalize(testo, Normalizer.Form.NFC);
        StringBuilder senzaAccenti = new StringBuilder(composto.length());
        for (char carattere : composto.toCharArray()) {
            int posizione = CON_ACCENTI.indexOf(carattere);
            senzaAccenti.append(posizione < 0 ? carattere : SENZA_ACCENTI.charAt(posizione));
        }
        return senzaAccenti.toString().toLowerCase(Locale.ROOT);
    }
}
