package it.unina.picus.utenze.interno.dominio;

import java.text.Normalizer;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Set;

/**
 * Confronta un codice fiscale già valido con i dati anagrafici dichiarati. Gestisce l'omocodia: le lettere
 * {@code LMNPQRSTUV} al posto delle cifre si leggono come {@code 0123456789}.
 */
public final class CoerenzaCodiceFiscale {

    /** Parte del codice fiscale che non corrisponde ai dati dichiarati. */
    public enum Parte { COGNOME, NOME, DATA_NASCITA, SESSO, LUOGO_NASCITA }

    private static final String VOCALI = "AEIOU";
    private static final String LETTERE_MESE = "ABCDEHLMPRST";
    private static final String CIFRE_OMOCODIA = "LMNPQRSTUV";
    private static final int SCARTO_SESSO_FEMMINILE = 40;

    private CoerenzaCodiceFiscale() {
    }

    /**
     * @param codiceFiscale codice già verificato con {@link CodiceFiscale#valido(String)}
     * @param nome nome dichiarato
     * @param cognome cognome dichiarato
     * @param dataNascita data di nascita dichiarata
     * @param femmina vero se il sesso anagrafico dichiarato è femminile
     * @param codiceLuogo codice catastale del luogo di nascita dichiarato
     * @return le parti del codice che non corrispondono; vuoto se tutto torna
     */
    public static Set<Parte> discordanze(String codiceFiscale, String nome, String cognome, LocalDate dataNascita,
            boolean femmina, String codiceLuogo) {
        String cifre = ripristinaCifre(codiceFiscale);
        Set<Parte> discordanti = EnumSet.noneOf(Parte.class);
        if (!codiceFiscale.startsWith(codiceCognome(cognome))) {
            discordanti.add(Parte.COGNOME);
        }
        if (!codiceFiscale.startsWith(codiceNome(nome), 3)) {
            discordanti.add(Parte.NOME);
        }
        int giorno = Integer.parseInt(cifre.substring(9, 11));
        boolean giornoFemminile = giorno > SCARTO_SESSO_FEMMINILE;
        if (giornoFemminile != femmina) {
            discordanti.add(Parte.SESSO);
        }
        int giornoDelMese = giornoFemminile ? giorno - SCARTO_SESSO_FEMMINILE : giorno;
        boolean dataUguale = Integer.parseInt(cifre.substring(6, 8)) == dataNascita.getYear() % 100
                && codiceFiscale.charAt(8) == LETTERE_MESE.charAt(dataNascita.getMonthValue() - 1)
                && giornoDelMese == dataNascita.getDayOfMonth();
        if (!dataUguale) {
            discordanti.add(Parte.DATA_NASCITA);
        }
        if (!luogoNelCodice(codiceFiscale).equals(codiceLuogo)) {
            discordanti.add(Parte.LUOGO_NASCITA);
        }
        return discordanti;
    }

    /** Codice catastale scritto nel codice fiscale, con le eventuali cifre sostituite da lettere ripristinate. */
    public static String luogoNelCodice(String codiceFiscale) {
        return codiceFiscale.substring(11, 12) + ripristinaCifre(codiceFiscale).substring(12, 15);
    }

    /** Sostituisce le lettere di omocodia con le cifre nelle posizioni numeriche. */
    private static String ripristinaCifre(String codiceFiscale) {
        char[] caratteri = codiceFiscale.toCharArray();
        for (int posizione : new int[] {6, 7, 9, 10, 12, 13, 14}) {
            int cifra = CIFRE_OMOCODIA.indexOf(caratteri[posizione]);
            if (cifra >= 0) {
                caratteri[posizione] = (char) ('0' + cifra);
            }
        }
        return new String(caratteri);
    }

    private static String codiceCognome(String cognome) {
        String lettere = soloLettere(cognome);
        return tre(consonanti(lettere) + vocali(lettere));
    }

    private static String codiceNome(String nome) {
        String lettere = soloLettere(nome);
        String consonanti = consonanti(lettere);
        if (consonanti.length() >= 4) {
            return "" + consonanti.charAt(0) + consonanti.charAt(2) + consonanti.charAt(3);
        }
        return tre(consonanti + vocali(lettere));
    }

    private static String tre(String lettere) {
        return (lettere + "XXX").substring(0, 3);
    }

    /** Maiuscole senza accenti, senza spazi né apostrofi. */
    private static String soloLettere(String testo) {
        String senzaAccenti = Normalizer.normalize(testo, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return senzaAccenti.toUpperCase(java.util.Locale.ROOT).replaceAll("[^A-Z]", "");
    }

    private static String consonanti(String lettere) {
        return lettere.chars().filter(c -> VOCALI.indexOf(c) < 0)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
    }

    private static String vocali(String lettere) {
        return lettere.chars().filter(c -> VOCALI.indexOf(c) >= 0)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
    }
}
