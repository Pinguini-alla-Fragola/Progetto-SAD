package it.unina.picus.utenze.api;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

/**
 * Sede e foto profilo delle OPT, con cui la mappa degli erogatori mostra ogni OPT nel punto in cui si trova.
 * La sede si converte in coordinate quando l'OPT la salva; la foto si salva già ridimensionata.
 */
public interface SediOptApi {

    /**
     * Legge sede e foto dell'OPT autenticata.
     *
     * @param opt identità ricavata dal server
     * @return sede corrente, con campi vuoti se non è ancora indicata
     */
    SedeOpt consultaSede(IdentitaAutenticata opt);

    /**
     * Salva l'indirizzo della sede dell'OPT autenticata e ne ricava le coordinate nel suo comune.
     *
     * @param opt identità ricavata dal server
     * @param indirizzo via e numero civico, senza il comune già presente nel profilo
     * @return sede aggiornata
     * @throws SedeOptNonValidaException se l'indirizzo non è valido o non si trova nel comune
     * @throws LocalizzazioneNonDisponibileException se il servizio che converte gli indirizzi non risponde
     */
    SedeOpt aggiornaSede(IdentitaAutenticata opt, String indirizzo);

    /**
     * Sostituisce la foto profilo dell'OPT autenticata con l'immagine indicata, ridimensionata.
     *
     * @param opt identità ricavata dal server
     * @param contenuto file PNG o JPEG
     * @return sede con la nuova versione della foto
     * @throws SedeOptNonValidaException se il file non è un'immagine ammessa
     */
    SedeOpt aggiornaFoto(IdentitaAutenticata opt, byte[] contenuto);

    /**
     * Toglie la foto profilo dell'OPT autenticata: sulla mappa torna l'icona predefinita.
     *
     * @param opt identità ricavata dal server
     * @return sede senza foto
     */
    SedeOpt rimuoviFoto(IdentitaAutenticata opt);

    /**
     * Posizioni delle OPT attive indicate, per la mappa del Banco. Una sola lettura, senza i byte delle foto.
     *
     * @param banco identità del Banco
     * @param ids OPT da collocare
     * @return una voce per ogni OPT attiva tra quelle indicate
     */
    List<PosizioneOpt> posizioniOpt(IdentitaAutenticata banco, Set<UUID> ids);

    /**
     * Foto profilo di un'OPT, visibile al Banco e all'OPT stessa.
     *
     * @param attore identità ricavata dal server
     * @param optId OPT di cui leggere la foto
     * @return foto, se l'OPT ne ha una
     */
    Optional<FotoOpt> foto(IdentitaAutenticata attore, UUID optId);

    /**
     * Sede di un'OPT.
     *
     * @param indirizzo via e numero civico indicati dall'OPT
     * @param latitudine latitudine WGS84 della sede
     * @param longitudine longitudine WGS84 della sede
     * @param fotoVersione versione della foto profilo, vuota senza foto
     */
    record SedeOpt(String indirizzo, Double latitudine, Double longitudine, Long fotoVersione) {
        /** Sede non ancora indicata e senza foto. */
        public static final SedeOpt VUOTA = new SedeOpt(null, null, null, null);
    }

    /**
     * Posizione di un'OPT sulla mappa.
     *
     * @param accountId OPT
     * @param indirizzo via e numero civico, vuoto se la sede non è indicata
     * @param latitudine latitudine WGS84, vuota se la sede non è indicata
     * @param longitudine longitudine WGS84, vuota se la sede non è indicata
     * @param fotoVersione versione della foto profilo, vuota senza foto
     */
    record PosizioneOpt(UUID accountId, String indirizzo, Double latitudine, Double longitudine, Long fotoVersione) {}

    /**
     * Foto profilo già ridimensionata.
     *
     * @param tipoMime {@code image/png} oppure {@code image/jpeg}
     * @param contenuto byte dell'immagine
     * @param versione versione corrente della foto
     */
    record FotoOpt(String tipoMime, byte[] contenuto, long versione) {
        @Override
        public boolean equals(Object altro) {
            return altro instanceof FotoOpt foto && versione == foto.versione
                    && Objects.equals(tipoMime, foto.tipoMime) && Arrays.equals(contenuto, foto.contenuto);
        }

        @Override
        public int hashCode() {
            return Objects.hash(tipoMime, Arrays.hashCode(contenuto), versione);
        }

        @Override
        public String toString() {
            return "FotoOpt[tipoMime=" + tipoMime + ", byte=" + (contenuto == null ? 0 : contenuto.length)
                    + ", versione=" + versione + "]";
        }
    }
}
