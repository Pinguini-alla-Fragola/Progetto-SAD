package it.unina.picus.utenze.interno.dominio;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.Locale;

/**
 * Nome e cognome di un operatore, ricavati dal nome dell'account. La registrazione lo compone come «nome cognome», ma
 * con più di due parole il confine è ambiguo («Maria Grazia Rossi»): vale quello per cui le prime sei lettere del
 * codice fiscale sono le lettere di cognome e nome. Se il codice manca o non indica un solo confine, il nome è la prima
 * parola. Il codice fiscale non viene validato.
 *
 * @param nome nome
 * @param cognome cognome; vuoto se il nome dell'account è una sola parola
 */
public record NomeCognome(String nome, String cognome) {

    private static final String VOCALI = "AEIOU";
    private static final int LETTERE_CODICE = 3;
    private static final int INIZIO_CODICE = 2 * LETTERE_CODICE;

    /**
     * @param nomeCompleto nome dell'account, nome prima del cognome
     * @param codiceFiscale codice fiscale dell'operatore; {@code null} se non registrato
     * @return nome e cognome
     */
    public static NomeCognome dividi(String nomeCompleto, String codiceFiscale) {
        String[] parole = nomeCompleto.strip().split("\\s+");
        if (parole.length < 2) {
            return new NomeCognome(parole[0], "");
        }
        NomeCognome primaParola = divisa(parole, 1);
        if (codiceFiscale == null || codiceFiscale.length() < INIZIO_CODICE) {
            return primaParola;
        }
        String inizio = codiceFiscale.substring(0, INIZIO_CODICE).toUpperCase(Locale.ROOT);
        NomeCognome trovata = null;
        for (int confine = 1; confine < parole.length; confine++) {
            NomeCognome candidata = divisa(parole, confine);
            if (inizio.equals(codiceCognome(candidata.cognome()) + codiceNome(candidata.nome()))) {
                if (trovata != null) {
                    return primaParola;
                }
                trovata = candidata;
            }
        }
        return trovata == null ? primaParola : trovata;
    }

    private static NomeCognome divisa(String[] parole, int confine) {
        return new NomeCognome(String.join(" ", Arrays.copyOfRange(parole, 0, confine)),
                String.join(" ", Arrays.copyOfRange(parole, confine, parole.length)));
    }

    /** Lettere del cognome nel codice fiscale: consonanti, poi vocali, poi X. */
    static String codiceCognome(String cognome) {
        String lettere = lettere(cognome);
        return completa(consonanti(lettere) + vocali(lettere));
    }

    /** Lettere del nome nel codice fiscale: con quattro consonanti o più, la prima, la terza e la quarta. */
    static String codiceNome(String nome) {
        String lettere = lettere(nome);
        String consonanti = consonanti(lettere);
        if (consonanti.length() > LETTERE_CODICE) {
            return "" + consonanti.charAt(0) + consonanti.charAt(2) + consonanti.charAt(LETTERE_CODICE);
        }
        return completa(consonanti + vocali(lettere));
    }

    private static String lettere(String testo) {
        return Normalizer.normalize(testo, Normalizer.Form.NFD).toUpperCase(Locale.ROOT).replaceAll("[^A-Z]", "");
    }

    private static String consonanti(String lettere) {
        return lettere.chars().filter(c -> VOCALI.indexOf(c) < 0)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
    }

    private static String vocali(String lettere) {
        return lettere.chars().filter(c -> VOCALI.indexOf(c) >= 0)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
    }

    private static String completa(String lettere) {
        return (lettere + "XXX").substring(0, LETTERE_CODICE);
    }
}
