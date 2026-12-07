package it.unina.picus.richieste.interno.dominio;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione.DatoPersonale;
import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione.Testo;

/**
 * Controlli sui formati degli identificativi, applicati al testo che il riconoscimento lascia in chiaro: un valore con
 * la forma di un'email, di un IBAN italiano, di un codice fiscale o di un numero di telefono italiano si sostituisce
 * anche se il modello non lo ha riconosciuto. Sono una rete di sicurezza indipendente dal modello, valida anche quando
 * il modello non è configurato.
 *
 * <p>Le espressioni lavorano su testi di al più qualche migliaio di caratteri e non hanno quantificatori annidati
 * ambigui: il tempo resta lineare nella lunghezza del testo.</p>
 */
final class FormatiIdentificativi {

    private static final Pattern IDENTIFICATIVO = Pattern.compile(Arrays.stream(Formato.values())
            .map(formato -> "(?<" + formato.gruppo() + ">" + formato.espressione + ")")
            .collect(Collectors.joining("|")), Pattern.CASE_INSENSITIVE);
    private static final Pattern SEPARATORI = Pattern.compile("[\\s.\\-/+]");

    private FormatiIdentificativi() {
    }

    /**
     * Scompone un testo in parti senza identificativi e identificativi da sostituire. Lo stesso valore, anche scritto
     * con separatori diversi, ha lo stesso riferimento.
     *
     * @param testo testo da controllare
     * @return frammenti nell'ordine del testo; nessuno se il testo è vuoto
     */
    static List<FrammentoDescrizione> scomponi(String testo) {
        Matcher identificativo = IDENTIFICATIVO.matcher(testo);
        List<FrammentoDescrizione> frammenti = new ArrayList<>();
        int inizio = 0;
        while (identificativo.find()) {
            aggiungiTesto(frammenti, testo.substring(inizio, identificativo.start()));
            frammenti.add(dato(identificativo));
            inizio = identificativo.end();
        }
        aggiungiTesto(frammenti, testo.substring(inizio));
        return frammenti;
    }

    /**
     * @param testo testo da controllare
     * @return se il testo contiene almeno un valore con la forma di un identificativo
     */
    static boolean contieneIdentificativi(String testo) {
        return IDENTIFICATIVO.matcher(testo).find();
    }

    private static void aggiungiTesto(List<FrammentoDescrizione> frammenti, String testo) {
        if (!testo.isEmpty()) {
            frammenti.add(new Testo(testo));
        }
    }

    private static DatoPersonale dato(Matcher identificativo) {
        Formato formato = Arrays.stream(Formato.values())
                .filter(candidato -> identificativo.group(candidato.gruppo()) != null)
                .findFirst()
                .orElseThrow();
        String valore = SEPARATORI.matcher(identificativo.group()).replaceAll("").toUpperCase(Locale.ROOT);
        return new DatoPersonale(formato.categoria, "formato:" + valore);
    }

    /** Formati controllati, in ordine di precedenza quando due iniziano nello stesso punto. */
    private enum Formato {
        EMAIL(CategoriaDatoPersonale.EMAIL,
                "(?<![\\w.%+-])[\\w.%+-]+@[a-z0-9-]+(?:\\.[a-z0-9-]+)*\\.[a-z]{2,}(?![\\w-])"),
        /** IBAN italiano di 27 caratteri, anche diviso in gruppi da spazi. */
        IBAN(CategoriaDatoPersonale.IBAN,
                "(?<![a-z0-9])IT(?: ?\\d){2} ?[a-z](?: ?\\d){10}(?: ?[a-z0-9]){12}(?![a-z0-9])"),
        /** Codice fiscale di una persona, anche con le lettere dell'omocodia al posto delle cifre. */
        CODICE_FISCALE(CategoriaDatoPersonale.CODICE_FISCALE,
                "(?<![a-z0-9])[a-z]{6}[0-9lmnp-v]{2}[abcdehlmprst][0-9lmnp-v]{2}[a-z][0-9lmnp-v]{3}[a-z](?![a-z0-9])"),
        /** Cellulare o fisso italiano, con prefisso internazionale facoltativo e cifre a gruppi. */
        TELEFONO(CategoriaDatoPersonale.TELEFONO,
                "(?<![\\w+])(?:(?:\\+|00)39[ .-]?)?(?:3\\d{2}|0\\d{1,3})[ .-]?\\d{3,4}[ .-]?\\d{3,4}(?!\\w)");

        private final CategoriaDatoPersonale categoria;
        private final String espressione;

        Formato(CategoriaDatoPersonale categoria, String espressione) {
            this.categoria = categoria;
            this.espressione = espressione;
        }

        /** Nome del gruppo nell'espressione complessiva: solo lettere, come richiesto dai gruppi con nome. */
        String gruppo() {
            return name().replace("_", "").toLowerCase(Locale.ROOT);
        }
    }
}
