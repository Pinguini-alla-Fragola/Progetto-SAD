package it.unina.picus.richieste.interno.dominio;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione.DatoPersonale;
import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione.Testo;

/**
 * Codice di sicurezza e scadenza di una carta di pagamento. Il modello riconosce il numero della carta ma non ha un
 * tipo per questi due dati, e una scadenza come «12/30» al più la legge come data, che resta in chiaro. Sono numeri
 * brevi, uguali a tanti altri, quindi si sostituiscono solo nel loro contesto:
 * <ul>
 * <li>il codice di sicurezza, di 3 o 4 cifre, dopo il suo nome: CVV, CVC, CVV2, CVC2, «codice di sicurezza», anche
 * con la lunghezza indicata prima del valore, come in «CVV (3 cifre): 987»;</li>
 * <li>la scadenza, mese e anno come «12/30» o «12/2030», dopo parole come «scadenza», «valida fino al» o «exp»,
 * solo se la descrizione parla di una carta;</li>
 * <li>la scadenza scritta subito dopo il numero della carta, anche seguita dal codice di sicurezza, come in
 * «12/30 987» o «12/30-987».</li>
 * </ul>
 * Il nome del dato resta leggibile («cvc [Codice di sicurezza 1]»); le date complete e gli importi restano in chiaro.
 *
 * <p>Tra il nome e il valore, e tra la lunghezza e il valore, sono ammessi al più
 * {@value #MASSIMO_TRA_NOME_E_VALORE} caratteri senza cifre: le espressioni non hanno quantificatori illimitati e il
 * tempo resta lineare nella lunghezza del testo.</p>
 */
final class DatiDellaCarta {

    static final int MASSIMO_TRA_NOME_E_VALORE = 15;

    private static final int OPZIONI = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final String INIZIO_PAROLA = "(?<![\\p{L}\\p{N}])";
    private static final String FINE_NOME = "(?!\\p{L})";
    private static final String TRA_NOME_E_VALORE = "[^\\p{N};!?]{0," + MASSIMO_TRA_NOME_E_VALORE + "}?";
    private static final String NOME_CODICE = "(?:cvv2?|cvc2?|cvn2?|codice\\s+(?:di\\s+)?(?:sicurezza|verifica)"
            + "|security\\s+code|card\\s+verification\\s+(?:code|value))";
    private static final String NOME_SCADENZA = "(?:scadenza|scadr[àa]|scade|scad\\.?"
            + "|valid[ao]\\s+(?:fino|sino)|valid\\s+(?:thru|through|until)|good\\s+thru"
            + "|expiry|expiration|expires|exp\\.?)";
    /** Lunghezza del codice scritta prima del valore: «(3 cifre)», «(3 o 4 cifre sul retro)», «di 3 cifre». */
    private static final String LUNGHEZZA = "(?:\\(\\s?[34](?:\\s?[o/\\-]\\s?[34])?(?:\\s[\\p{L}\\s]{0,20})?\\)"
            + "|(?<!\\p{L})(?:a|di|da)\\s[34](?:\\s?[o/\\-]\\s?[34])?\\s(?:cifre|numeri|caratteri|digits))";
    private static final String CODICE = "(?<codice>\\d{3,4})(?!\\p{N})(?![/.,:\\-]\\p{N})";
    /** Data completa valida: giorno, mese e anno con lo stesso separatore, come «12/10/2026» o «05-12-26». */
    private static final String DATA_COMPLETA = "(?:0?[1-9]|[12]\\d|3[01])\\s?(?<separatoredata>[/\\-])\\s?"
            + "(?:0?[1-9]|1[0-2])\\s?\\k<separatoredata>\\s?(?:(?:19|20)\\d{2}|\\d{2})(?!\\p{N})";
    /**
     * Mese da 1 a 12 e anno di due o quattro cifre, se non è l'inizio di una data completa valida e non continua con
     * un punto e altre cifre. «12/30/9876» non è una data: 30 non è un mese.
     */
    private static final String SCADENZA = "(?<!\\p{N})(?!" + DATA_COMPLETA + ")"
            + "(?<scadenza>(?:0?[1-9]|1[0-2])\\s?[/\\-]\\s?(?:20)?\\d{2})(?!\\p{N})(?!\\s?\\.\\s?\\p{N})";

    /** Nome del codice, lunghezza facoltativa e valore: prima e dopo la lunghezza vale lo stesso limite. */
    private static final String CODICE_CON_NOME = INIZIO_PAROLA + NOME_CODICE + FINE_NOME + TRA_NOME_E_VALORE
            + "(?:" + LUNGHEZZA + TRA_NOME_E_VALORE + ")?" + CODICE;

    private static final Pattern SOLO_CODICE = Pattern.compile(CODICE_CON_NOME, OPZIONI);
    private static final Pattern CODICE_O_SCADENZA = Pattern.compile(CODICE_CON_NOME
            + "|" + INIZIO_PAROLA + NOME_SCADENZA + FINE_NOME + TRA_NOME_E_VALORE + SCADENZA, OPZIONI);
    /**
     * Scadenza, ed eventualmente codice, all'inizio del testo che segue il numero della carta. Qui tre o quattro cifre
     * dopo la scadenza sono il codice, anche dopo un trattino o una barra, a meno che la sequenza sia una data
     * completa valida.
     */
    private static final Pattern DOPO_IL_NUMERO = Pattern.compile(
            "[\\s,;:\\-]{0,3}" + SCADENZA + "(?:[\\s,;:/\\-]{1,3}" + CODICE + ")?", OPZIONI);
    /** Parole che dicono che la descrizione parla di una carta di pagamento. */
    private static final Pattern CARTA = Pattern.compile(INIZIO_PAROLA + "(?:" + NOME_CODICE
            + "|carta\\s+(?:di\\s+)?(?:credito|debito|pagamento)|(?:carta\\s+)?prepagata|bancomat|postepay"
            + "|visa|mastercard|american\\s+express|amex|(?:credit|debit)\\s+card)" + FINE_NOME, OPZIONI);

    private DatiDellaCarta() {
    }

    /**
     * Sostituisce codice di sicurezza e scadenza nelle parti di testo della descrizione.
     *
     * @param frammenti descrizione scomposta, senza parti di testo consecutive
     * @return frammenti nell'ordine del testo, con i dati della carta separati dal testo intorno
     */
    static List<FrammentoDescrizione> scomponi(List<? extends FrammentoDescrizione> frammenti) {
        boolean parlaDiUnaCarta = frammenti.stream().anyMatch(DatiDellaCarta::parlaDiUnaCarta);
        List<FrammentoDescrizione> risultato = new ArrayList<>(frammenti.size());
        FrammentoDescrizione precedente = null;
        for (FrammentoDescrizione frammento : frammenti) {
            if (frammento instanceof Testo testo) {
                risultato.addAll(scomponi(testo.valore(), parlaDiUnaCarta, numeroDellaCarta(precedente)));
            } else {
                risultato.add(frammento);
            }
            precedente = frammento;
        }
        return risultato;
    }

    private static boolean parlaDiUnaCarta(FrammentoDescrizione frammento) {
        return switch (frammento) {
            case Testo testo -> CARTA.matcher(testo.valore()).find();
            case DatoPersonale _ -> numeroDellaCarta(frammento);
        };
    }

    private static boolean numeroDellaCarta(FrammentoDescrizione frammento) {
        return frammento instanceof DatoPersonale dato && dato.categoria() == CategoriaDatoPersonale.CARTA_DI_PAGAMENTO;
    }

    private static List<FrammentoDescrizione> scomponi(String testo, boolean parlaDiUnaCarta, boolean dopoIlNumero) {
        var parti = new Parti(testo);
        if (dopoIlNumero) {
            Matcher seguito = DOPO_IL_NUMERO.matcher(testo);
            if (seguito.lookingAt()) {
                parti.sostituisci(seguito);
            }
        }
        Matcher dato = (parlaDiUnaCarta ? CODICE_O_SCADENZA : SOLO_CODICE).matcher(testo)
                .region(parti.cursore(), testo.length())
                .useTransparentBounds(true)
                .useAnchoringBounds(false);
        while (dato.find()) {
            parti.sostituisci(dato);
        }
        return parti.chiudi();
    }

    /** Divide il testo in parti in chiaro e valori da sostituire, nell'ordine. */
    private static final class Parti {
        private final String testo;
        private final List<FrammentoDescrizione> frammenti = new ArrayList<>();
        private int cursore;

        Parti(String testo) {
            this.testo = testo;
        }

        int cursore() {
            return cursore;
        }

        /** Sostituisce i gruppi {@code scadenza} e {@code codice} trovati, se ci sono, nell'ordine del testo. */
        void sostituisci(Matcher trovato) {
            valore(trovato, "scadenza", CategoriaDatoPersonale.SCADENZA_CARTA);
            valore(trovato, "codice", CategoriaDatoPersonale.CODICE_SICUREZZA);
        }

        private void valore(Matcher trovato, String gruppo, CategoriaDatoPersonale categoria) {
            if (!trovato.namedGroups().containsKey(gruppo) || trovato.start(gruppo) < 0) {
                return;
            }
            int inizio = trovato.start(gruppo);
            if (inizio > cursore) {
                frammenti.add(new Testo(testo.substring(cursore, inizio)));
            }
            String cifre = trovato.group(gruppo).replaceAll("\\D", "");
            frammenti.add(new DatoPersonale(categoria, "formato:" + cifre));
            cursore = trovato.end(gruppo);
        }

        List<FrammentoDescrizione> chiudi() {
            if (cursore < testo.length()) {
                frammenti.add(new Testo(testo.substring(cursore)));
            }
            return frammenti;
        }
    }
}
