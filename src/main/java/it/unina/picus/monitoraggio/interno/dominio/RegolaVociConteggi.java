package it.unina.picus.monitoraggio.interno.dominio;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.LongPredicate;

import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.VoceMisura;
import it.unina.picus.shared.Errori;

/**
 * Controlla le voci di un invio di conteggi trimestrali prima di salvarle: misura esistente, voce ammessa nel
 * trimestre, valore non negativo e nessuna voce ripetuta per la stessa misura. Raccoglie gli errori di tutte le voci
 * e li segnala insieme, perché una sola voce non valida blocca l'intero invio.
 */
public final class RegolaVociConteggi {

    static final String VOCE_NON_VALIDA = "Voce non valida.";
    static final String MISURA_NON_VALIDA = "La misura selezionata non è valida.";
    static final String VOCE_NON_AMMESSA = "Voce del tracciato non valida o non attiva.";
    static final String VALORE_NEGATIVO = "Il conteggio non può essere negativo (usa 0 per dichiarare zero).";
    static final String VOCE_DUPLICATA = "Voce duplicata per la stessa misura nel medesimo invio.";
    private static final String CONTROLLA = "Controlla i campi dei conteggi trimestrali.";

    private final Set<String> vociAmmesse;
    private final LongPredicate misuraEsiste;

    /**
     * @param vociAmmesse codici delle voci ammessi nel trimestre
     * @param misuraEsiste dice se il catalogo conosce la misura
     */
    public RegolaVociConteggi(Set<String> vociAmmesse, LongPredicate misuraEsiste) {
        this.vociAmmesse = Set.copyOf(vociAmmesse);
        this.misuraEsiste = Objects.requireNonNull(misuraEsiste, "misuraEsiste");
    }

    /**
     * Codice della voce come si salva: senza spazi esterni, vuoto se manca.
     *
     * @param voce voce inviata
     * @return codice ripulito
     */
    public static String codice(VoceMisura voce) {
        return voce.voce() == null ? "" : voce.voce().trim();
    }

    /**
     * @param voci voci dell'invio, nell'ordine ricevuto
     * @throws DatiConteggiNonValidiException con gli errori di tutte le voci, se almeno una non è valida
     */
    public void verifica(List<VoceMisura> voci) {
        Errori errori = new Errori();
        Set<String> giaInviate = new HashSet<>();
        for (int i = 0; i < voci.size(); i++) {
            verificaVoce(voci.get(i), "voci[" + i + "]", giaInviate, errori);
        }
        if (!errori.vuoto()) {
            throw new DatiConteggiNonValidiException(CONTROLLA, errori.perCampo());
        }
    }

    private void verificaVoce(VoceMisura voce, String percorso, Set<String> giaInviate, Errori errori) {
        if (voce == null) {
            errori.aggiungi(percorso, VOCE_NON_VALIDA);
            return;
        }
        if (voce.misuraId() <= 0 || !misuraEsiste.test(voce.misuraId())) {
            errori.aggiungi("misuraId", MISURA_NON_VALIDA);
        }
        String codice = codice(voce);
        // Una voce ripetuta si segnala come tale anche se non è ammessa.
        if (!giaInviate.add(voce.misuraId() + "::" + codice)) {
            errori.aggiungi(percorso + ".voce", VOCE_DUPLICATA);
        }
        if (codice.isEmpty() || !vociAmmesse.contains(codice)) {
            errori.aggiungi(percorso + ".voce", VOCE_NON_AMMESSA);
        }
        if (voce.valore() < 0) {
            errori.aggiungi(percorso + ".valore", VALORE_NEGATIVO);
        }
    }
}
