package it.unina.picus.monitoraggio.web;

import java.util.List;

import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.VoceMisura;
import it.unina.picus.monitoraggio.interno.dominio.PeriodoRendicontazione;
import it.unina.picus.shared.Errori;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Corpo della registrazione dei conteggi trimestrali. I tipi li controlla il lettore rigoroso condiviso, senza
 * coercizione dei numeri frazionari; qui restano i campi obbligatori e il periodo.
 *
 * @param anno anno del trimestre
 * @param trimestre numero del trimestre, da 1 a 4
 * @param voci conteggi per misura e voce
 */
@JsonRigoroso(campo = "voci", messaggio = RegistrazioneConteggiJson.MESSAGGIO_STRUTTURA)
record RegistrazioneConteggiJson(
        @FormatoJson(RegistrazioneConteggiJson.MESSAGGIO_ANNO) Integer anno,
        @FormatoJson(RegistrazioneConteggiJson.MESSAGGIO_TRIMESTRE) Integer trimestre,
        @FormatoJson(RegistrazioneConteggiJson.MESSAGGIO_VOCI) List<VoceJson> voci) {

    static final String MESSAGGIO_STRUTTURA = "Sono ammessi solo i campi anno, trimestre e voci.";
    static final String MESSAGGIO_ANNO = "L'anno deve essere un numero intero.";
    static final String MESSAGGIO_TRIMESTRE = "Il trimestre deve essere un numero intero tra 1 e 4.";
    static final String MESSAGGIO_VOCI = "Inserisci almeno una voce valida.";
    private static final String MESSAGGIO_CONTROLLA = "Controlla i campi dei conteggi trimestrali.";

    /**
     * Richiesta pronta per il servizio.
     *
     * @param trimestre periodo dei conteggi
     * @param voci conteggi letti
     */
    record RichiestaLetta(Trimestre trimestre, List<VoceMisura> voci) {}

    /**
     * Conteggio di una voce per una misura.
     *
     * @param misuraId identificativo della misura
     * @param voce codice della voce
     * @param valore conteggio; come testo solo oltre {@value LettoreConteggio#MASSIMO_INTERO_SICURO_JS}
     */
    @JsonRigoroso(messaggio = VoceJson.MESSAGGIO_STRUTTURA)
    record VoceJson(
            @FormatoJson(VoceJson.MESSAGGIO_MISURA) Long misuraId,
            @FormatoJson(VoceJson.MESSAGGIO_VOCE) String voce,
            @FormatoJson(VoceJson.MESSAGGIO_VALORE) @JsonDeserialize(using = LettoreConteggio.class) Long valore) {

        static final String MESSAGGIO_STRUTTURA = "Struttura della voce non valida.";
        static final String MESSAGGIO_MISURA = "L'identificativo della misura deve essere un numero intero.";
        static final String MESSAGGIO_VOCE = "Indica il codice della voce.";
        static final String MESSAGGIO_VALORE = "Il conteggio deve essere un numero intero non negativo.";

        private void verifica(String percorso, Errori errori) {
            if (misuraId == null) {
                errori.aggiungi(percorso + ".misuraId", MESSAGGIO_MISURA);
            }
            if (voce == null) {
                errori.aggiungi(percorso + ".voce", MESSAGGIO_VOCE);
            }
            if (valore == null) {
                errori.aggiungi(percorso + ".valore", MESSAGGIO_VALORE);
            }
        }

        private VoceMisura letta() {
            return new VoceMisura(misuraId, voce, valore);
        }
    }

    /**
     * Periodo e voci, dopo aver controllato che ci siano tutti i campi obbligatori.
     *
     * @return richiesta per il servizio
     * @throws DatiConteggiNonValidiException se manca un campo, con tutti i campi da completare
     */
    RichiestaLetta richiesta() {
        Errori errori = new Errori();
        if (anno == null) {
            errori.aggiungi("anno", MESSAGGIO_ANNO);
        }
        if (trimestre == null) {
            errori.aggiungi("trimestre", MESSAGGIO_TRIMESTRE);
        }
        if (voci == null || voci.isEmpty()) {
            errori.aggiungi("voci", MESSAGGIO_VOCI);
        } else {
            for (int i = 0; i < voci.size(); i++) {
                voci.get(i).verifica("voci[" + i + "]", errori);
            }
        }
        if (!errori.vuoto()) {
            throw new DatiConteggiNonValidiException(MESSAGGIO_CONTROLLA, errori.perCampo());
        }
        return new RichiestaLetta(PeriodoRendicontazione.leggi(anno, trimestre),
                voci.stream().map(VoceJson::letta).toList());
    }
}
