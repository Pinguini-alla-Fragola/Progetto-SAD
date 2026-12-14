package it.unina.picus.monitoraggio.interno.esportazione;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Un elenco del modello ripetuto tante volte quante servono: le righe della prima voce si copiano per ogni voce, le
 * altre voci del modello si tolgono e le righe sotto l'elenco scorrono in su o in giù. Scorrono con loro i riferimenti
 * che le indicano: celle, formule, unioni, interruzione di pagina, dimensione del foglio, cella attiva e catena di
 * calcolo. Le formule che sommano le voci dell'elenco le riscrive chi compila, perché solo lui sa quante sono.
 *
 * @param prima prima riga dell'elenco nel modello
 * @param righePerVoce righe di una voce, compresa quella vuota che la separa dalla successiva
 * @param voci voci dell'elenco nel modello
 * @param volte voci da scrivere
 * @param colonne colonne che ogni voce deve avere nella sua prima riga, anche se il modello non ha la cella
 */
record ElencoRipetuto(int prima, int righePerVoce, int voci, int volte, Set<String> colonne) {

    private static final Pattern RIGA = Pattern.compile("<row r=\"([0-9]+)\"([^>]*?)(?:/>|>(.*?)</row>)",
            Pattern.DOTALL);
    private static final Pattern CELLA = Pattern.compile("<c r=\"([A-Z]{1,3})([0-9]+)\"");
    private static final Pattern FORMULA = Pattern.compile("<f>([^<]*)</f>");
    /** Un riferimento A1 in una formula, anche assoluto, ma non il nome di una funzione o di un foglio. */
    private static final Pattern RIFERIMENTO = Pattern.compile(
            "(?<![A-Za-z0-9_.$])(\\$?[A-Z]{1,3}\\$?)([0-9]{1,7})(?![0-9A-Za-z_(!])");
    private static final Pattern INTERVALLO = Pattern.compile("(ref|sqref|activeCell)=\"([^\"]*)\"");
    private static final Pattern INTERRUZIONE = Pattern.compile("<brk id=\"([0-9]+)\"");
    private static final Pattern RIGA_CATENA = Pattern.compile("<c r=\"([A-Z]{1,3})([0-9]+)\"");
    private static final Pattern INIZIO_DATI = Pattern.compile("<sheetData>|<sheetData/>");

    /**
     * @param prima prima riga dell'elenco nel modello, da 1
     * @param righePerVoce righe di una voce, almeno una
     * @param voci voci dell'elenco nel modello, almeno una
     * @param volte voci da scrivere, anche nessuna
     * @param colonne colonne da garantire nella prima riga di ogni voce
     */
    ElencoRipetuto {
        if (prima < 1 || righePerVoce < 1 || voci < 1 || volte < 0) {
            throw new IllegalArgumentException("Elenco da ripetere non valido");
        }
        colonne = new TreeSet<>(colonne);
    }

    /** {@return la prima riga sotto l'elenco nel modello} */
    int sotto() {
        return prima + righePerVoce * voci;
    }

    /** {@return di quante righe scorre chi sta sotto l'elenco} */
    int scarto() {
        return righePerVoce * (volte - voci);
    }

    /**
     * @param rigaDelModello riga fuori dall'elenco, come nel modello
     * @return la stessa riga nel file compilato
     */
    int riga(int rigaDelModello) {
        if (rigaDelModello >= prima && rigaDelModello < sotto()) {
            throw new IllegalArgumentException("Riga dentro l'elenco: si indica con la voce");
        }
        return rigaDelModello >= sotto() ? rigaDelModello + scarto() : rigaDelModello;
    }

    /**
     * @param voce voce dell'elenco, da 0
     * @return la prima riga della voce nel file compilato
     */
    int rigaDellaVoce(int voce) {
        if (voce < 0 || voce >= volte) {
            throw new IllegalArgumentException("Voce fuori dall'elenco");
        }
        return prima + righePerVoce * voce;
    }

    /**
     * @param foglio foglio del modello
     * @return il foglio con l'elenco ripetuto e i riferimenti sotto spostati
     */
    String applicaAlFoglio(String foglio) {
        Matcher inizio = INIZIO_DATI.matcher(foglio);
        int fineDati = foglio.indexOf("</sheetData>");
        if (!inizio.find() || fineDati < 0) {
            throw new IllegalStateException("Foglio senza righe");
        }
        String prima = foglio.substring(0, inizio.end());
        String dati = foglio.substring(inizio.end(), fineDati);
        String dopo = foglio.substring(fineDati);
        return spostaIntervalli(prima) + spostaFormule(righe(dati)) + spostaIntervalli(spostaInterruzioni(dopo));
    }

    /**
     * @param catena catena di calcolo del modello
     * @return la catena con le celle sotto l'elenco spostate
     */
    String applicaAllaCatena(String catena) {
        return RIGA_CATENA.matcher(catena).replaceAll(trovata -> Matcher.quoteReplacement("<c r=\"" + trovata.group(1)
                + spostata(Integer.parseInt(trovata.group(2))) + "\""));
    }

    private String righe(String dati) {
        StringBuilder risultato = new StringBuilder(dati.length());
        List<String> modelloVoce = new ArrayList<>();
        boolean scritto = false;
        Matcher riga = RIGA.matcher(dati);
        int ultimo = 0;
        while (riga.find()) {
            risultato.append(dati, ultimo, riga.start());
            ultimo = riga.end();
            int numero = Integer.parseInt(riga.group(1));
            if (numero >= prima && !scritto) {
                if (numero < prima + righePerVoce) {
                    modelloVoce.add(riga.group());
                }
                if (numero < sotto()) {
                    continue;
                }
            }
            if (numero >= sotto() && !scritto) {
                risultato.append(copie(modelloVoce));
                scritto = true;
            }
            risultato.append(numero < prima ? riga.group() : rinumera(riga.group(), numero, spostata(numero)));
        }
        if (!scritto) {
            risultato.append(copie(modelloVoce));
        }
        return risultato.append(dati.substring(ultimo)).toString();
    }

    private String copie(List<String> modelloVoce) {
        StringBuilder copie = new StringBuilder();
        for (int voce = 0; voce < volte; voce++) {
            for (String riga : modelloVoce) {
                Matcher numero = RIGA.matcher(riga);
                numero.lookingAt();
                int originale = Integer.parseInt(numero.group(1));
                int nuova = originale + righePerVoce * voce;
                String copia = rinumera(riga, originale, nuova).replaceFirst(" spans=\"[^\"]*\"", "");
                copie.append(originale == prima ? conColonne(copia, nuova) : copia);
            }
        }
        return copie.toString();
    }

    /** Aggiunge le celle mancanti delle colonne richieste, vuote e in ordine di colonna. */
    private String conColonne(String riga, int numero) {
        String risultato = riga;
        for (String colonna : colonne) {
            if (risultato.contains("<c r=\"" + colonna + numero + "\"")) {
                continue;
            }
            String cella = "<c r=\"" + colonna + numero + "\"/>";
            Matcher celle = CELLA.matcher(risultato);
            int dove = -1;
            while (celle.find()) {
                if (confronta(celle.group(1), colonna) > 0) {
                    dove = celle.start();
                    break;
                }
            }
            if (risultato.endsWith("/>") && !risultato.contains("</row>")) {
                risultato = risultato.substring(0, risultato.length() - 2) + ">" + cella + "</row>";
            } else if (dove < 0) {
                int chiusura = risultato.lastIndexOf("</row>");
                risultato = risultato.substring(0, chiusura) + cella + risultato.substring(chiusura);
            } else {
                risultato = risultato.substring(0, dove) + cella + risultato.substring(dove);
            }
        }
        return risultato;
    }

    private static int confronta(String colonna, String altra) {
        return colonna.length() != altra.length() ? Integer.compare(colonna.length(), altra.length())
                : colonna.compareTo(altra);
    }

    private static String rinumera(String riga, int da, int a) {
        if (da == a) {
            return riga;
        }
        String testa = riga.replaceFirst("<row r=\"" + da + "\"", "<row r=\"" + a + "\"");
        return CELLA.matcher(testa).replaceAll(cella -> Matcher.quoteReplacement(
                Integer.parseInt(cella.group(2)) == da ? "<c r=\"" + cella.group(1) + a + "\"" : cella.group()));
    }

    private String spostaFormule(String dati) {
        return FORMULA.matcher(dati).replaceAll(formula -> Matcher.quoteReplacement("<f>"
                + spostaRiferimenti(formula.group(1)) + "</f>"));
    }

    private String spostaIntervalli(String parte) {
        return INTERVALLO.matcher(parte).replaceAll(attributo -> Matcher.quoteReplacement(attributo.group(1) + "=\""
                + spostaRiferimenti(attributo.group(2)) + "\""));
    }

    private String spostaInterruzioni(String parte) {
        // L'interruzione è sopra la riga indicata, contata da zero: la riga da 1 è quella dopo.
        return INTERRUZIONE.matcher(parte).replaceAll(brk -> {
            int sopra = Integer.parseInt(brk.group(1)) + 1;
            return "<brk id=\"" + (spostata(sopra) - 1) + "\"";
        });
    }

    private String spostaRiferimenti(String testo) {
        return RIFERIMENTO.matcher(testo).replaceAll(riferimento -> Matcher.quoteReplacement(riferimento.group(1)
                + spostata(Integer.parseInt(riferimento.group(2)))));
    }

    private int spostata(int riga) {
        return riga >= sotto() ? riga + scarto() : riga;
    }
}
