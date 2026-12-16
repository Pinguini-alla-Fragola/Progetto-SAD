package it.unina.picus.catalogo.api;

import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;

import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Tipi condivisi di misure, comuni e offerta territoriale. Non è un servizio: le operazioni sono nei
 * contratti implementati dal modulo, {@link ConsultazioneCatalogoApi}, {@link RicercaErogatoriApi},
 * {@link GestioneOffertaOptApi} e {@link SelezioneMisureApi}. I comandi di modifica verificano sul
 * server il ruolo e, per l'offerta, la titolarità.
 */
public final class CatalogoApi {

    private CatalogoApi() {
    }

    /**
     * Dati aggiornabili di una misura.
     *
     * @param codice codice della misura nel catalogo
     * @param nome denominazione mostrata agli utenti
     * @param descrizione descrizione della misura
     * @param erogabileADistanza indica se la misura ammette l'erogazione a distanza
     */
    public record DatiMisura(String codice, String nome, String descrizione, boolean erogabileADistanza) {}

    /**
     * Misura di catalogo selezionabile quando attiva e risolvibile anche per le consultazioni storiche.
     *
     * @param id identificativo stabile della misura
     * @param dati dati di catalogo della misura
     * @param attiva indica se la misura è attualmente selezionabile
     */
    public record Misura(long id, DatiMisura dati, boolean attiva) {}

    /**
     * Comune censito da Catalogo.
     *
     * @param codice identificativo usato nelle richieste e nei profili
     * @param nome denominazione visualizzata
     * @param codiceIstat codice statistico ISTAT a sei cifre con eventuali zeri iniziali, oppure {@code null}
     * @param provincia denominazione della provincia o città metropolitana, oppure {@code null}
     * @param siglaProvincia sigla automobilistica a due lettere, oppure {@code null}
     * @param cittaMetropolitana indica se l'ente sovracomunale è una città metropolitana
     */
    public record Comune(
            String codice,
            String nome,
            String codiceIstat,
            String provincia,
            String siglaProvincia,
            boolean cittaMetropolitana) {

        /**
         * Costruttore essenziale per i riferimenti privi di metadati provinciali.
         *
         * @param codice identificativo usato nelle richieste e nei profili
         * @param nome denominazione visualizzata
         */
        public Comune(String codice, String nome) {
            this(codice, nome, null, null, null, false);
        }

        /**
         * Restituisce la descrizione della provincia o città metropolitana per distinguere eventuali omonimie.
         *
         * @return descrizione territoriale formattata oppure stringa vuota se assente
         */
        public String descrizioneTerritoriale() {
            if (provincia == null || provincia.isBlank()) {
                return "";
            }
            String prefisso = cittaMetropolitana ? "Città metropolitana di " : "Provincia di ";
            return siglaProvincia != null && !siglaProvincia.isBlank()
                    ? prefisso + provincia + " (" + siglaProvincia + ")"
                    : prefisso + provincia;
        }

        /**
         * Restituisce la denominazione completa del comune affiancata dal riferimento provinciale.
         *
         * @return nome del comune con provincia o città metropolitana quando disponibile
         */
        public String etichettaCompleta() {
            String territorio = descrizioneTerritoriale();
            return territorio.isEmpty() ? nome : nome + " — " + territorio;
        }
    }

    /**
     * Opzione di erogazione compatibile con la misura e il territorio.
     *
     * @param accountId account organizzativo OPT o personale dell'operatore
     * @param nomeVisualizzato nome dell'erogatore mostrato al Banco
     * @param tipo tipologia funzionale dell'erogatore
     * @param comuneCodice comune dell'erogatore che lo rende compatibile: quello della richiesta, se l'erogatore ci
     *                     lavora, altrimenti un suo comune confinante
     * @param ambito relazione territoriale o opzione di erogazione a distanza
     * @param altriComuni altri comuni di lavoro dell'operatore nella richiesta o nei comuni confinanti, vuoto per le
     *                    OPT e per l'erogazione a distanza
     */
    public record ErogatoreCompatibile(UUID accountId, String nomeVisualizzato, TipoErogatore tipo, String comuneCodice,
            AmbitoErogazione ambito, List<String> altriComuni) {

        /** Crea una copia immutabile degli altri comuni di lavoro. */
        public ErogatoreCompatibile {
            altriComuni = List.copyOf(altriComuni);
        }

        /**
         * Opzione di un erogatore che lavora in un solo comune del territorio.
         *
         * @param accountId account organizzativo OPT o personale dell'operatore
         * @param nomeVisualizzato nome dell'erogatore mostrato al Banco
         * @param tipo tipologia funzionale dell'erogatore
         * @param comuneCodice comune dell'erogatore che lo rende compatibile
         * @param ambito relazione territoriale o opzione di erogazione a distanza
         */
        public ErogatoreCompatibile(UUID accountId, String nomeVisualizzato, TipoErogatore tipo, String comuneCodice,
                AmbitoErogazione ambito) {
            this(accountId, nomeVisualizzato, tipo, comuneCodice, ambito, List.of());
        }
    }

    /**
     * Dichiarazione di offerta riferita a una misura del catalogo.
     *
     * @param misuraId identificativo stabile della misura offerta
     * @param tramiteProfessionista indica se la OPT si avvale di un professionista esterno
     * @param fasce orari settimanali, vuoti per le sole offerte storiche da completare
     * @param versioneOrari versione degli orari letti, da indicare quando li si sostituisce
     */
    public record OffertaOpt(long misuraId, boolean tramiteProfessionista, List<FasciaSettimanale> fasce,
            int versioneOrari) {
        /** Conserva una copia immutabile degli orari dichiarati. */
        public OffertaOpt {
            fasce = List.copyOf(fasce);
        }

        /**
         * Dichiarazione da registrare, senza una versione letta.
         *
         * @param misuraId identificativo stabile della misura offerta
         * @param tramiteProfessionista indica se la OPT si avvale di un professionista esterno
         * @param fasce orari settimanali della misura
         */
        public OffertaOpt(long misuraId, boolean tramiteProfessionista, List<FasciaSettimanale> fasce) {
            this(misuraId, tramiteProfessionista, fasce, 0);
        }
    }

    /**
     * Intervallo settimanale in ora civile di Roma, con precisione al minuto.
     *
     * @param giorno giorno ISO, da 1 (lunedì) a 7 (domenica)
     * @param inizio apertura inclusa in formato HH:mm
     * @param fine chiusura esclusa in formato HH:mm
     */
    public record FasciaSettimanale(int giorno, String inizio, String fine) {
        private static final Pattern ORA = Pattern.compile("(?:[01][0-9]|2[0-3]):[0-5][0-9]");

        /** Rifiuta giorni inesistenti, estremi incompleti e intervalli vuoti o invertiti. */
        public FasciaSettimanale {
            if (giorno < 1 || giorno > 7) {
                throw new IllegalArgumentException("Indica un giorno della settimana");
            }
            if (!orarioValido(inizio) || !orarioValido(fine)) {
                throw new IllegalArgumentException("Indica gli orari in HH:mm");
            }
            if (inizio.compareTo(fine) >= 0) {
                throw new IllegalArgumentException("La fine deve essere successiva all’inizio");
            }
        }

        /** Il formato canonico HH:mm mantiene anche l'ordine cronologico nel confronto fra stringhe. */
        private static boolean orarioValido(String ora) {
            return ora != null && ORA.matcher(ora).matches();
        }
    }

    /** Opzioni di ricerca compatibili con il comune della richiesta. */
    public enum AmbitoErogazione {
        /** Erogatore nello stesso comune. */
        STESSO_COMUNE,
        /** Erogatore in un comune confinante. */
        COMUNE_LIMITROFO,
        /** Centro PICUS in modalità a distanza. */
        CENTRO_PICUS_A_DISTANZA
    }
}
