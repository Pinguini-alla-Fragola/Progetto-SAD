package it.unina.picus.monitoraggio.interno.dominio;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;

/**
 * Regole di una bozza di categorie, in un solo punto: controllo delle voci richieste dal Banco, valori predefiniti
 * (definizione uguale alla descrizione, ordine di inserimento, codici generati) e controllo della versione.
 *
 * <p>I controlli sono in due passi, come vede il Banco: prima ogni voce, con la riga e il campo da correggere;
 * poi, se le voci sono leggibili, codice e descrizione della versione, presenza di voci e codici duplicati.
 */
public final class BozzaCategorie {

    private static final String DATI_NON_VALIDI = "Dati della versione categorie non validi.";
    /** Base e suffisso, con il separatore, restano entro i 64 caratteri della colonna {@code codice} (V26). */
    private static final int LUNGHEZZA_BASE_CODICE = 48;
    private static final int LUNGHEZZA_SUFFISSO_CODICE = 12;

    /**
     * Voce di categoria come la indica il Banco: i campi facoltativi assumono i valori predefiniti.
     *
     * @param codice codice della voce, oppure vuoto per generarlo dalla descrizione
     * @param descrizione etichetta della voce
     * @param definizione definizione operativa, oppure vuota per usare la descrizione
     * @param ordine posizione nel modulo, oppure assente per usare quella di inserimento
     */
    public record VoceRichiesta(String codice, String descrizione, String definizione, Integer ordine) {}

    private BozzaCategorie() {
    }

    /**
     * Controlla le voci richieste e le completa con i valori predefiniti.
     *
     * @param richieste voci nell'ordine indicato dal Banco, anche assenti
     * @return voci della versione, vuote se non ne sono state indicate
     * @throws DatiConteggiNonValidiException con un errore per ogni riga e campo da correggere
     */
    public static List<VoceCategoriaVersione> voci(List<VoceRichiesta> richieste) {
        if (richieste == null) {
            return List.of();
        }
        Map<String, String> errori = new LinkedHashMap<>();
        for (int i = 0; i < richieste.size(); i++) {
            verificaVoce(richieste.get(i), "voci[" + i + "]", errori);
        }
        if (!errori.isEmpty()) {
            throw new DatiConteggiNonValidiException(DATI_NON_VALIDI, errori);
        }
        Set<String> codiciUsati = new HashSet<>();
        for (VoceRichiesta voce : richieste) {
            if (presente(voce.codice())) {
                codiciUsati.add(voce.codice());
            }
        }
        List<VoceCategoriaVersione> risultato = new ArrayList<>(richieste.size());
        for (int i = 0; i < richieste.size(); i++) {
            VoceRichiesta v = richieste.get(i);
            String codice = presente(v.codice()) ? v.codice() : nuovoCodice(v.descrizione(), codiciUsati);
            String definizione = definizioneIndicata(v.definizione()) ? v.definizione() : v.descrizione();
            risultato.add(new VoceCategoriaVersione(codice, v.descrizione(), definizione,
                    v.ordine() != null ? v.ordine() : i));
        }
        return List.copyOf(risultato);
    }

    /**
     * Codice della nuova versione: quello indicato, oppure uno generato se manca.
     *
     * @param richiesto codice indicato dal Banco, anche vuoto
     * @return codice da usare per la versione
     */
    public static String codiceVersione(String richiesto) {
        return presente(richiesto) ? richiesto : "v-" + UUID.randomUUID();
    }

    /**
     * Controlla una nuova versione: codice, descrizione e voci.
     *
     * @param codiceVersione codice della versione
     * @param descrizione descrizione della versione
     * @param voci voci già controllate con {@link #voci(List)}
     * @throws DatiConteggiNonValidiException con un errore per ogni campo da correggere
     */
    public static void verificaNuovaVersione(String codiceVersione, String descrizione,
            List<VoceCategoriaVersione> voci) {
        Map<String, String> errori = new LinkedHashMap<>();
        if (!TracciatoSchedaOperatore.codiceCategoriaValido(codiceVersione)) {
            errori.put("codiceVersione", "Codice versione non valido.");
        }
        verificaDescrizioneEVoci(descrizione, voci, errori);
    }

    /**
     * Controlla la descrizione e le voci di una versione già esistente.
     *
     * @param descrizione descrizione della versione
     * @param voci voci già controllate con {@link #voci(List)}
     * @throws DatiConteggiNonValidiException con un errore per ogni campo da correggere
     */
    public static void verificaModifica(String descrizione, List<VoceCategoriaVersione> voci) {
        verificaDescrizioneEVoci(descrizione, voci, new LinkedHashMap<>());
    }

    private static void verificaDescrizioneEVoci(String descrizione, List<VoceCategoriaVersione> voci,
            Map<String, String> errori) {
        if (!LimitiCategorie.testoValido(descrizione, LimitiCategorie.MAX_DESCRIZIONE)) {
            errori.put("descrizione",
                    "Descrizione della versione obbligatoria (max " + LimitiCategorie.MAX_DESCRIZIONE + " caratteri).");
        }
        if (voci.isEmpty()) {
            errori.put("voci", "Inserisci almeno una categoria nel tracciato.");
        }
        Set<String> codici = new HashSet<>();
        for (int i = 0; i < voci.size(); i++) {
            if (!codici.add(voci.get(i).codice())) {
                errori.put("voci[" + i + "].codice", "Codice categoria duplicato nella stessa versione.");
            }
        }
        if (!errori.isEmpty()) {
            throw new DatiConteggiNonValidiException(DATI_NON_VALIDI, errori);
        }
    }

    /** Controlla la voce prima di costruire il record, così ogni errore indica la riga e il campo da correggere. */
    private static void verificaVoce(VoceRichiesta v, String prefisso, Map<String, String> errori) {
        if (v == null) {
            errori.put(prefisso, "Oggetto categoria obbligatorio.");
            return;
        }
        if (presente(v.codice()) && !TracciatoSchedaOperatore.codiceCategoriaValido(v.codice())) {
            errori.put(prefisso + ".codice", "Codice categoria non valido.");
        }
        if (!LimitiCategorie.testoValido(v.descrizione(), LimitiCategorie.MAX_DESCRIZIONE)) {
            errori.put(prefisso + ".descrizione", "Descrizione della categoria obbligatoria (max "
                    + LimitiCategorie.MAX_DESCRIZIONE + " caratteri).");
        }
        if (definizioneIndicata(v.definizione()) && v.definizione().trim().length() > LimitiCategorie.MAX_DEFINIZIONE) {
            errori.put(prefisso + ".definizione",
                    "Definizione operativa troppo lunga (max " + LimitiCategorie.MAX_DEFINIZIONE + " caratteri).");
        }
        if (v.ordine() != null && v.ordine() < 0) {
            errori.put(prefisso + ".ordine", "Ordine della categoria non negativo richiesto.");
        }
    }

    /** Una categoria nuova riceve un codice leggibile, ricavato dalla descrizione, e mai già usato. */
    private static String nuovoCodice(String descrizione, Set<String> codiciUsati) {
        String base = Normalizer.normalize(descrizione, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9]+", "_")
                .replaceAll("(^_)|(_$)", "");
        if (base.isEmpty()) {
            base = "CATEGORIA";
        }
        if (base.length() > LUNGHEZZA_BASE_CODICE) {
            base = base.substring(0, LUNGHEZZA_BASE_CODICE);
        }
        String candidato;
        do {
            // Una categoria nuova non deve riusare per errore il codice di una voce storica.
            candidato = base + "_" + UUID.randomUUID().toString().replace("-", "")
                    .substring(0, LUNGHEZZA_SUFFISSO_CODICE);
        } while (!codiciUsati.add(candidato));
        return candidato;
    }

    private static boolean presente(String testo) {
        return testo != null && !testo.isBlank();
    }

    /** Una definizione fatta di soli spazi o caratteri di controllo vale come non indicata. */
    private static boolean definizioneIndicata(String definizione) {
        return definizione != null && !definizione.trim().isBlank();
    }
}
